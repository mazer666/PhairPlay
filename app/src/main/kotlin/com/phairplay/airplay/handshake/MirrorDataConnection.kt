package com.phairplay.airplay.handshake

import com.phairplay.airplay.StreamStats
import com.phairplay.util.Logger
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import javax.crypto.Cipher

/**
 * MirrorDataConnection — the data connection of the AirPlay mirroring: it accepts the
 * sender, reads its packets, decrypts them and survives a connection that the sender
 * closes and opens again.
 *
 * WHY: the sender may close the data connection and open a new one when it changes the
 * picture size — the phone is rotated (issue #30). The session is still up, so the
 * receiver waits a short while for the new connection instead of ending the mirror.
 *
 * THE KEYSTREAM: the AES-CTR keystream belongs to the *stream* (the SETUP), not to the
 * TCP connection — the counter continues over a new connection, as in RPiPlay, where the
 * AES context is created once per mirror session. If the sender restarts its counter for
 * the new connection, the picture after the reconnect would be garbled; the log and the
 * debug overlay show it, and DT-22 proves it on a television.
 *
 * Example:
 *   MirrorDataConnection(
 *       serverSocket = serverSocket,
 *       cipher = cipher,
 *       isRunning = { running },
 *       onFrame = { enqueue(MirrorFrameQueue.Frame(it)) },
 *       onConfig = { parseConfig(it)?.let { config -> enqueue(config) } },
 *       onReconnect = { queue.clear() },
 *   ).run()
 */
internal class MirrorDataConnection(
    private val serverSocket: ServerSocket,
    private val cipher: Cipher,
    /** True while the session is up. */
    private val isRunning: () -> Boolean,
    /** Handles one decrypted video frame (Annex-B). */
    private val onFrame: (ByteArray) -> Unit,
    /** Handles one configuration payload (payload type 1). */
    private val onConfig: (ByteArray) -> Unit,
    /** Called after the sender opened a new connection. */
    private val onReconnect: () -> Unit,
    /** How long the reader waits for the connection that the sender opens again. */
    private val reconnectWaitMs: Int = RECONNECT_WAIT_MS,
) {
    private var reconnects = 0

    /**
     * Accepts the sender and reads its packets until the session is over.
     */
    fun run() {
        var socket = accept(BLOCKING)
        while (isRunning() && socket != null) {
            StreamStats.videoStage = "waiting config"
            Logger.i("Mirror data connection from ${socket.inetAddress.hostAddress}")
            readFrames(socket)
            if (!isRunning()) break
            if (MirrorReconnectPlan.decide(isRunning(), reconnects) ==
                MirrorReconnectPlan.Action.END_SESSION
            ) {
                break
            }
            val next = awaitReconnect() ?: break
            socket = next
        }
    }

    /**
     * Waits for the connection that the sender opens again.
     *
     * @return the new connection, or null when the sender did not come back
     */
    private fun awaitReconnect(): Socket? {
        reconnects++
        StreamStats.videoReconnects.incrementAndGet()
        Logger.i("Mirror: the data connection ended — waiting ${reconnectWaitMs} ms for a new one")
        val socket = accept(reconnectWaitMs)
        if (socket == null) {
            Logger.i("Mirror: no new data connection — the session is over")
            return null
        }
        Logger.i("Mirror: the sender reconnected — the decoder resynchronises at the next keyframe")
        onReconnect()
        return socket
    }

    /**
     * Accepts a connection.
     *
     * @param timeoutMs how long to wait; [BLOCKING] waits forever
     * @return the connection, or null when none arrived in time
     */
    private fun accept(timeoutMs: Int): Socket? {
        serverSocket.soTimeout = timeoutMs
        return try {
            serverSocket.accept()
        } catch (e: SocketTimeoutException) {
            null
        } finally {
            serverSocket.soTimeout = BLOCKING
        }
    }

    /**
     * Reads the packets of one connection until it ends.
     *
     * The packets are the 128-byte header plus the payload: payload type 0 is the
     * encrypted video (AVCC), payload type 1 the configuration (SPS/PPS).
     */
    private fun readFrames(socket: Socket) {
        val input = socket.getInputStream()
        val header = ByteArray(128)
        while (isRunning() && !socket.isClosed) {
            if (!readFully(input, header, 128)) break
            val payloadSize = leInt(header, 0)
            val payloadType = leShort(header, 4) and 0xFF
            if (payloadSize <= 0 || payloadSize > MAX_PAYLOAD) {
                Logger.w("Mirror: bad payloadSize=${payloadSize} type=${payloadType} — stopping")
                break
            }
            val payload = ByteArray(payloadSize)
            if (!readFully(input, payload, payloadSize)) break
            when (payloadType) {
                0 -> {
                    StreamStats.videoReceived.incrementAndGet()
                    // ALWAYS advance the AES-CTR keystream, in order, for every video
                    // payload — skipping any packet desyncs the keystream and corrupts
                    // all later frames.
                    val annexB = MirrorCrypto.avccToAnnexB(cipher.update(payload))
                    if (annexB.isNotEmpty()) {
                        onFrame(annexB)
                    } else {
                        StreamStats.videoInvalid.incrementAndGet()
                    }
                }
                1 -> onConfig(payload)
                else -> Logger.v("Mirror: ignoring payload type ${payloadType} (${payloadSize} B)")
            }
        }
        runCatching { socket.close() }
    }

    /** Reads [len] bytes; false when the peer closed the connection. */
    private fun readFully(input: InputStream, buf: ByteArray, len: Int): Boolean {
        var read = 0
        while (read < len) {
            val n = input.read(buf, read, len - read)
            if (n == -1) return false
            read += n
        }
        return true
    }

    /** Little-endian int of the header. */
    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    /** Little-endian short of the header. */
    private fun leShort(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    companion object {
        /** Accept without a timeout — the sender may take its time. */
        private const val BLOCKING = 0

        /** How long the reader waits for the connection that the sender opens again. */
        private const val RECONNECT_WAIT_MS = 3_000

        /** Sanity cap per payload (8 MB). */
        private const val MAX_PAYLOAD = 8 * 1024 * 1024
    }
}

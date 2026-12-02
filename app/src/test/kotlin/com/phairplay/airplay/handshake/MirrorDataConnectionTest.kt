package com.phairplay.airplay.handshake

import com.phairplay.airplay.StreamStats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * MirrorDataConnectionTest — proves that the receiver reads the packets of the sender and
 * survives a data connection that the sender closes and opens again.
 *
 * WHY: the sender may restart the data connection when it changes the picture size (the
 * phone is rotated, issue #30). A receiver that ends the mirror at the first closed socket
 * would never show the new orientation.
 */
class MirrorDataConnectionTest {

    private val aesKey = ByteArray(16) { it.toByte() }
    private val ecdhSecret = ByteArray(16) { (it + 7).toByte() }
    private val streamConnectionId = 42L

    private lateinit var serverSocket: ServerSocket

    // The cipher of the sender. ONE cipher for the whole test: the AES-CTR keystream
    // belongs to the stream, not to the TCP connection — the counter continues over a
    // new connection (the assumption of MirrorDataConnection).
    private val clientCipher = MirrorCrypto.streamCipher(aesKey, ecdhSecret, streamConnectionId)

    private val frames = mutableListOf<ByteArray>()
    private val configs = mutableListOf<ByteArray>()
    private var reconnects = 0

    @Before fun setUp() {
        StreamStats.resetVideo()
        serverSocket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    }

    @After fun tearDown() {
        runCatching { serverSocket.close() }
    }

    @Test fun `the sender may open a new connection after the first one ended`() {
        val reader = startReader()
        sendVideoPayload()
        sendVideoPayload()
        reader.join(5000)

        assertEquals(2, frames.size)
        assertEquals(1, reconnects)
        assertEquals(1L, StreamStats.videoReconnects.get())
    }

    @Test fun `the mirror ends when the sender does not come back`() {
        val reader = startReader()
        sendVideoPayload()
        reader.join(5000)

        assertEquals(1, frames.size)
        assertTrue("the reader must stop when no new connection arrives", !reader.isAlive)
        assertEquals(1L, StreamStats.videoReconnects.get())
    }

    @Test fun `a configuration payload reaches the configuration handler`() {
        val reader = startReader()
        val client = Socket("127.0.0.1", serverSocket.localPort)
        writePacket(client, payloadType = 1, payload = byteArrayOf(0x67, 0x42, 0x00, 0x1E))
        client.close()
        reader.join(5000)

        assertEquals(1, configs.size)
        assertEquals(0x67, configs[0][0].toInt() and 0xFF)
    }

    /** Starts the reader in its own thread — it blocks until the session is over. */
    private fun startReader(): Thread {
        val thread = Thread {
            MirrorDataConnection(
                serverSocket = serverSocket,
                cipher = MirrorCrypto.streamCipher(aesKey, ecdhSecret, streamConnectionId),
                isRunning = { true },
                onFrame = { frames.add(it) },
                onConfig = { configs.add(it) },
                onReconnect = { reconnects++ },
                reconnectWaitMs = 2000,
            ).run()
        }
        thread.isDaemon = true
        thread.start()
        return thread
    }

    /** Opens a connection, sends one video payload and closes it again. */
    private fun sendVideoPayload() {
        val client = Socket("127.0.0.1", serverSocket.localPort)
        // One AVCC NAL unit: the four-byte length in front of the payload.
        val nal = byteArrayOf(0x65.toByte(), 0x11, 0x22)
        val avcc = byteArrayOf(0, 0, 0, nal.size.toByte()) + nal
        writePacket(client, payloadType = 0, payload = clientCipher.update(avcc))
        client.close()
    }

    /** Writes the 128-byte header and the payload, the way the sender does. */
    private fun writePacket(client: Socket, payloadType: Int, payload: ByteArray) {
        val header = ByteArray(128)
        header[0] = payload.size.toByte()
        header[1] = (payload.size shr 8).toByte()
        header[2] = (payload.size shr 16).toByte()
        header[3] = (payload.size shr 24).toByte()
        header[4] = payloadType.toByte()
        val out: OutputStream = client.getOutputStream()
        out.write(header)
        out.write(payload)
        out.flush()
    }
}

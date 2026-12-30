package com.phairplay.miracast

import com.phairplay.airplay.RtspRequest
import com.phairplay.airplay.RtspRequestReader
import com.phairplay.airplay.RtspResponse
import com.phairplay.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import android.view.Surface
import java.io.DataInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket

/**
 * WfdRtspServer — The WFD RTSP control server a Miracast sender talks to.
 *
 * WHAT: Accepts one WFD RTSP client on port 7236, answers the WFD-specific RTSP methods
 * (OPTIONS, GET_PARAMETER, SET_PARAMETER, SETUP, PLAY, PAUSE, TEARDOWN) and reports the
 * start and the end of a mirroring session.
 *
 * WHY: The WFD RTSP control channel is a protocol of its own — its methods and its sink
 * parameters differ from AirPlay's RTSP — and it had ended up in the same file as the
 * Wi-Fi Direct advertisement of [MiracastReceiver]. Advertisement and session control
 * are easier to read, review and change on their own once the server owns its file.
 *
 * HOW: [MiracastReceiver] creates one server, starts it on its coroutine scope as soon
 * as the P2P service is advertised and stops it when the receiver stops. The two
 * callbacks report the session transitions back to the receiver.
 *
 * Example:
 *   val server = WfdRtspServer(onSessionStarted = { connect() }, onSessionStopped = { disconnect() })
 *   server.start(scope)   // opens port 7236
 *   server.stop()         // closes the socket and reports the end of the session
 */
internal class WfdRtspServer(
    private val surfaceProvider: () -> Surface? = { null },
    private val onSessionStarted: () -> Unit,
    private val onSessionStopped: () -> Unit
) {
    private val requestReader = RtspRequestReader(
        maxMessageBytes = MAX_MESSAGE_BYTES,
        maxPhotoBytes = MAX_MESSAGE_BYTES
    )

    @Volatile private var running = false
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var activeClient: Socket? = null
    private var currentCSeq = 0
    private var sessionStarted = false

    fun start(scope: CoroutineScope) {
        if (running) return
        running = true
        scope.launch(Dispatchers.IO) {
            runServer(this)
        }
    }

    fun stop() {
        running = false
        try {
            activeClient?.close()
            serverSocket?.close()
        } catch (e: Exception) {
            Logger.e("Error closing WFD RTSP sockets (non-fatal)", e)
        }
        activeClient = null
        serverSocket = null
        if (sessionStarted) {
            sessionStarted = false
            onSessionStopped()
        }
    }

    @Synchronized private fun claim(socket: Socket): Boolean {
        if (!running || activeClient != null) return false
        activeClient = socket
        return true
    }

    fun connect(scope: CoroutineScope, address: java.net.InetAddress, port: Int, control: Socket?): Socket? {
        if (!address.isSiteLocalAddress || port !in 1024..65535 || !scope.isActive) return null
        val socket = Socket()
        if (!claim(socket)) {
            socket.close()
            return null
        }
        scope.launch(Dispatchers.IO) {
            socket.use {
                try {
                    socket.connect(java.net.InetSocketAddress(address, port), 5000)
                    WfdSession(surfaceProvider) {
                        if (!sessionStarted && running) {
                            sessionStarted = true
                            onSessionStarted()
                        }
                    }.run(socket)
                } catch (e: Exception) {
                    if (running) Logger.w("WFD source disconnected: ${e.javaClass.simpleName}")
                } finally {
                    if (sessionStarted) {
                        sessionStarted = false
                        onSessionStopped()
                    }
                    activeClient = null
                }
            }
        }.invokeOnCompletion {
            runCatching { socket.close() }
            runCatching { control?.close() }
        }
        return socket
    }

    private fun runServer(scope: CoroutineScope) {
        try {
            serverSocket = ServerSocket(MiracastReceiver.WFD_RTSP_PORT)
            Logger.i("WFD RTSP server listening on port ${MiracastReceiver.WFD_RTSP_PORT}")
            while (running && scope.isActive) {
                val client = serverSocket!!.accept()
                if (!running || activeClient != null) {
                    client.use { runCatching { sendServiceUnavailable(it) } }
                    continue
                }
                if (!client.inetAddress.isSiteLocalAddress && !client.inetAddress.isLoopbackAddress) {
                    client.close()
                    continue
                }
                if (!claim(client)) { client.close(); continue }
                scope.launch(Dispatchers.IO) {
                    try {
                        handleClient(client)
                    } finally {
                        activeClient = null
                    }
                }
            }
        } catch (e: Exception) {
            if (running) Logger.e("WFD RTSP server error", e)
        } finally {
            serverSocket?.close()
        }
    }

    private fun handleClient(socket: Socket) {
        val video = WfdVideo(surfaceProvider)
        try {
            socket.soTimeout = 15_000
            val input = DataInputStream(socket.getInputStream().buffered(16 * 1024))
            val media by lazy { WfdTransport(video::render) }
            var setup = false
            var playing = false
            val output = socket.getOutputStream()
            while (running && !socket.isClosed) {
                input.mark(1)
                val first = input.read()
                if (first < 0) break
                if (first == 36) {
                    require(playing)
                    media.readPacket(input)
                    continue
                }
                require(first in 65..90)
                input.reset()
                val request = requestReader.read(input) ?: break
                when (request.method) {
                    "SETUP" -> {
                        require(!setup && request.headers["Transport"] == "RTP/AVP/TCP;unicast;interleaved=0-1")
                        setup = true
                    }
                    "PLAY", "PAUSE" -> {
                        require(setup && request.headers["Session"] == WFD_SESSION_ID)
                        playing = request.method == "PLAY"
                    }
                }
                currentCSeq = request.headers["CSeq"]?.toIntOrNull() ?: 0
                if (request.method == "TEARDOWN") video.finish()
                val response = routeRequest(request)
                sendResponse(output, response)
                if (request.method == "TEARDOWN") break
            }
        } catch (e: Exception) {
            if (running) Logger.e("Error handling WFD RTSP client", e)
        } finally {
            try {
                socket.close()
            } catch (e: Exception) {
                Logger.e("Error closing WFD RTSP client socket (non-fatal)", e)
            }
            runCatching { video.close() }.onFailure { Logger.w("WFD decoder release failed") }
            if (sessionStarted) {
                sessionStarted = false
                onSessionStopped()
            }
        }
    }

    internal fun routeRequest(request: RtspRequest): RtspResponse {
        Logger.d("WFD RTSP request received")
        return when (request.method) {
            "OPTIONS" -> RtspResponse(
                statusCode = 200,
                statusMessage = "OK",
                headers = mapOf("Public" to "org.wfa.wfd1.0, GET_PARAMETER, SET_PARAMETER")
            )
            "GET_PARAMETER" -> RtspResponse(
                statusCode = 200,
                statusMessage = "OK",
                headers = mapOf("Content-Type" to "text/parameters"),
                body = sinkParameters()
            )
            "SET_PARAMETER" -> RtspResponse(statusCode = 200, statusMessage = "OK")
            "SETUP" -> RtspResponse(
                statusCode = 200,
                statusMessage = "OK",
                headers = mapOf(
                    "Session" to WFD_SESSION_ID,
                    "Transport" to "RTP/AVP/TCP;unicast;interleaved=0-1"
                )
            )
            "PLAY" -> {
                if (!sessionStarted) {
                    sessionStarted = true
                    onSessionStarted()
                }
                RtspResponse(
                    statusCode = 200,
                    statusMessage = "OK",
                    headers = mapOf("Session" to WFD_SESSION_ID)
                )
            }
            "PAUSE" -> RtspResponse(
                statusCode = 200,
                statusMessage = "OK",
                headers = mapOf("Session" to WFD_SESSION_ID)
            )
            "TEARDOWN" -> RtspResponse(
                statusCode = 200,
                statusMessage = "OK",
                headers = mapOf("Session" to WFD_SESSION_ID)
            )
            else -> RtspResponse(statusCode = 501, statusMessage = "Not Implemented")
        }
    }

    private fun sinkParameters(): String =
        listOf(
            "wfd_audio_codecs: LPCM 00000003 00",
            "wfd_video_formats: 00 00 02 10 0001FFFF 00000000 00000000 00 0000 0000 00 none none",
            "wfd_client_rtp_ports: RTP/AVP/TCP;unicast 0 0 mode=play",
            "wfd_content_protection: none",
            "wfd_display_edid: none",
            "wfd_coupled_sink: none",
            "wfd_connector_type: 05"
        ).joinToString(separator = "\r\n", postfix = "\r\n")

    private fun sendResponse(outputStream: OutputStream, response: RtspResponse) {
        val sb = StringBuilder()
        sb.append("${response.protocol} ${response.statusCode} ${response.statusMessage}\r\n")
        sb.append("CSeq: $currentCSeq\r\n")
        sb.append("Server: PhairPlay/1.0\r\n")
        response.headers.forEach { (key, value) -> sb.append("$key: $value\r\n") }
        if (response.body.isNotEmpty()) {
            sb.append("Content-Length: ${response.body.toByteArray(Charsets.UTF_8).size}\r\n")
        }
        sb.append("\r\n")
        sb.append(response.body)
        outputStream.write(sb.toString().toByteArray(Charsets.UTF_8))
        outputStream.flush()
    }

    private fun sendServiceUnavailable(socket: Socket) {
        val response = "RTSP/1.0 503 Service Unavailable\r\nCSeq: 0\r\n\r\n"
        socket.outputStream.write(response.toByteArray(Charsets.UTF_8))
        socket.outputStream.flush()
    }

    companion object {
        private const val MAX_MESSAGE_BYTES = 65536
        private const val WFD_SESSION_ID = "PhairPlayWfdSession"
    }
}

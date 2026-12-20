package com.phairplay.miracast

import android.view.Surface
import com.phairplay.util.Logger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * Run one negotiated UDP session on an already connected local RTSP socket.
 * The media worker owns both codecs so a slow surface cannot block keepalives.
 */
internal class WfdSession(private val surface: () -> Surface?, private val started: () -> Unit) {
    @Volatile private var playing = false

    fun run(socket: Socket) {
        socket.soTimeout = 15000
        DatagramSocket(0, socket.localAddress).use { udp ->
            udp.receiveBufferSize = 512 * 1024
            udp.soTimeout = 1000
            val worker = thread(name = "WFD media") {
                try {
                    receive(udp, socket)
                } catch (e: Exception) {
                    if (!udp.isClosed) Logger.w("WFD media stopped: ${e.javaClass.simpleName}")
                    socket.close()
                }
            }
            try {
                WfdControl(udp.localPort) { play ->
                    if (play && !playing) started()
                    playing = play
                    socket.soTimeout = 65000
                }.run(socket.getInputStream().buffered(), socket.getOutputStream())
            } finally {
                udp.close()
                worker.join()
            }
        }
    }

    private fun receive(udp: DatagramSocket, socket: Socket) {
        WfdAudio().use { audio ->
            WfdVideo(surface, audio::displayTime).use { video ->
                val mux = WfdMux(video::render, audio::play, video::discontinuity)
                val data = ByteArray(1329)
                val packet = DatagramPacket(data, data.size)
                var sourcePort = -1
                while (!udp.isClosed) {
                    packet.length = data.size
                    try {
                        udp.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (e: java.net.SocketException) {
                        if (udp.isClosed) break else throw e
                    }
                    if (!playing || packet.address != socket.inetAddress) continue
                    if (sourcePort < 0) sourcePort = packet.port
                    if (sourcePort == packet.port) mux.accept(data, packet.length)
                }
                mux.finish()
                video.finish()
            }
        }
    }
}

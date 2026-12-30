package com.phairplay.miracast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import org.junit.Assert.*
import org.junit.Test

/**
 * Check sink negotiation, sample conversion and loss handling without a radio.
 * Run ./gradlew :test-runner:test --tests '*WfdSessionTest'.
 */
class WfdSessionTest {
    @Test fun infrastructureRequiresSourceIdAndNonPrivilegedPort() {
        val request = byteArrayOf(0,28,1,1,2,0,2,28,68,3,0,16) + ByteArray(16)
        assertEquals(7236, sourcePort(DataInputStream(request.inputStream())))
        for (i in listOf(1,2,3,4,6,7,9,11)) {
            val bad = request.copyOf().also { it[i] = 0 }
            assertThrows(IllegalArgumentException::class.java) { sourcePort(DataInputStream(bad.inputStream())) }
        }
    }

    @Test fun sinkNegotiatesUdpAndRespondsToKeepalive() {
        fun request(method: String, body: String = "") =
            "$method * RTSP/1.0\r\nCSeq: 5\r\nContent-Length: ${body.length}\r\n\r\n$body"
        fun ok(seq: Int) = "RTSP/1.0 200 OK\r\nCSeq: $seq\r\nSession: mirror;timeout=30\r\n\r\n"
        val exchange = request("OPTIONS") + ok(1) +
            request("GET_PARAMETER", "wfd_audio_codecs\r\nwfd_client_rtp_ports\r\n") +
            request("SET_PARAMETER", "wfd_video_formats: 28 00 02 04 00000020 00000000 00000000\r\n" +
                "wfd_presentation_URL: rtsp://192.168.1.2/wfd1.0/streamid=0 none\r\n") +
            request("SET_PARAMETER", "wfd_trigger_method: SETUP") + ok(2) + ok(3) +
            request("GET_PARAMETER") + request("SET_PARAMETER", "wfd_trigger_method: PAUSE") + ok(4) +
            request("SET_PARAMETER", "wfd_trigger_method: PLAY") + ok(5) +
            request("SET_PARAMETER", "wfd_trigger_method: TEARDOWN") + ok(6)
        val states = mutableListOf<Boolean>()
        val output = ByteArrayOutputStream()
        WfdControl(19000) { states.add(it) }.run(exchange.byteInputStream(), output)
        assertEquals(listOf(true, false, true), states)
        for (expected in listOf("OPTIONS *", "LPCM 00000002", "client_port=19000", "SETUP rtsp:",
            "PLAY rtsp:", "Session: mirror\r\n", "PAUSE rtsp:", "TEARDOWN rtsp:")) {
            assertTrue(expected, expected in output.toString())
        }
    }

    @Test fun rejectsOversizedMessagesAndUnsolicitedPlay() {
        for (message in listOf("OPTIONS * RTSP/1.0\r\nContent-Length: 65536\r\n\r\n",
            "RTSP/1.0 200 OK\r\nCSeq: 1\r\n\r\n", "A".repeat(16385))) {
            assertThrows(IllegalArgumentException::class.java) {
                WfdControl(19000) { fail() }.run(message.byteInputStream(), ByteArrayOutputStream())
            }
        }
    }

    @Test fun swapsStereoSamplesAndRejectsInconsistentUnitCount() {
        val samples = byteArrayOf(-96,1,0,17,1,2,3,4) + ByteArray(956)
        assertEquals(960, unpackLpcm(samples, samples.size))
        assertArrayEquals(byteArrayOf(2,1,4,3), samples.copyOfRange(4,8))
        samples[1] = 2
        assertThrows(IllegalArgumentException::class.java) { unpackLpcm(samples, samples.size) }
    }

    @Test fun separatesTracksAndDropsPartialPictureOnLoss() {
        val events = mutableListOf<String>()
        val mux = WfdMux({ _, n, _ -> events.add("video $n") },
            { _, n, _ -> events.add("audio $n") }, { events.add("loss") })
        fun feed(seq: Int, audio: Boolean) {
            val packet = ByteArray(200)
            packet[0] = -128
            packet[1] = 33
            packet[3] = seq.toByte()
            byteArrayOf(71,65,if (audio) 2 else 1,16,0,0,1,if (audio) -67 else -32,
                0,if (audio) -78 else 0,-128,-128,5,33,0,1,0,1).copyInto(packet,12)
            mux.accept(packet, packet.size)
        }
        feed(0,false)
        feed(1,true)
        feed(3,false)
        mux.finish()
        assertEquals(listOf("audio 170","loss","video 170"), events)
        assertThrows(IllegalArgumentException::class.java) { mux.accept(ByteArray(1329),1329) }
    }
}

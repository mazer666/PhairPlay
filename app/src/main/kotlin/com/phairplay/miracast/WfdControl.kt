package com.phairplay.miracast

import java.io.InputStream
import java.io.OutputStream
import java.net.URI

/**
 * Performs the sink side of WFD M1–M7. Feed run with the source socket streams.
 * Presentation URLs are opaque RTSP targets and never open another connection.
 */
internal class WfdControl(private val port: Int, private val playback: (Boolean) -> Unit) {
    private var sequence = 0
    private var pending = ""
    private var url = ""
    private var session = ""
    private var options = false
    private var configured = false

    fun run(input: InputStream, output: OutputStream) {
        while (true) {
            val message = read(input) ?: return
            val cseq = requireNotNull(message.headers["cseq"]?.toIntOrNull())
            require(cseq >= 0)
            if (message.start.startsWith("RTSP/1.0 ")) {
                require(cseq == sequence && message.start.split(' ')[1] == "200")
                val method = pending
                pending = ""
                when (method) {
                    "OPTIONS" -> options = true
                    "SETUP" -> {
                        session = requireNotNull(message.headers["session"]).substringBefore(';').trim()
                        require(session.matches(Regex("[A-Za-z0-9_.+-]{1,128}")))
                        send(output, "PLAY")
                    }
                    "PLAY" -> playback(true)
                    "PAUSE" -> playback(false)
                    "TEARDOWN" -> return
                    else -> error("Unexpected WFD response")
                }
                continue
            }
            require(message.start.endsWith(" RTSP/1.0"))
            val method = message.start.substringBefore(' ')
            val fields = message.body.lines().filter { it.isNotBlank() }
                .associate { it.substringBefore(':').trim() to it.substringAfter(':', "").trim() }
            var trigger = ""
            var headers = ""
            var body = ""
            when (method) {
                "OPTIONS" -> {
                    require(sequence == 0)
                    headers = "Public: org.wfa.wfd1.0, GET_PARAMETER, SET_PARAMETER\r\n"
                    trigger = "OPTIONS"
                }
                "GET_PARAMETER" -> {
                    require(options)
                    body = capabilities.filterKeys { it in fields }.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
                    if (body.isNotEmpty()) headers = "Content-Type: text/parameters\r\nContent-Length: ${body.length}\r\n"
                    if (session.isNotEmpty()) headers += "Session: $session\r\n"
                }
                "SET_PARAMETER" -> {
                    require(options)
                    fields["wfd_presentation_URL"]?.let {
                        require(session.isEmpty())
                        url = it.substringBefore(' ')
                        val uri = URI(url)
                        require(url.length <= 2048 && uri.scheme == "rtsp" && uri.host != null && uri.userInfo == null)
                    }
                    fields["wfd_audio_codecs"]?.let { require(it == "none" || it.startsWith("LPCM 00000002 ")) }
                    fields["wfd_content_protection"]?.let { require(it == "none") }
                    fields["wfd_client_rtp_ports"]?.let { require(it == capabilities["wfd_client_rtp_ports"]) }
                    fields["wfd_video_formats"]?.let {
                        val values = it.split(Regex(" +"))
                        require(values.size >= 7 && values[2] in listOf("01", "02"))
                        require(values[4].toInt(16) in setOf(1, 32, 128))
                        configured = true
                    }
                    trigger = fields["wfd_trigger_method"].orEmpty()
                    require(trigger in setOf("", "SETUP", "PAUSE", "PLAY", "TEARDOWN"))
                    if (trigger == "SETUP") require(configured && url.isNotEmpty() && session.isEmpty())
                    else if (trigger.isNotEmpty()) require(session.isNotEmpty())
                }
                "TEARDOWN" -> {
                    output.write("RTSP/1.0 200 OK\r\nCSeq: $cseq\r\n\r\n".toByteArray())
                    output.flush()
                    return
                }
                else -> error("Unexpected WFD method")
            }
            output.write("RTSP/1.0 200 OK\r\nCSeq: $cseq\r\n$headers\r\n$body".toByteArray())
            output.flush()
            if (trigger.isNotEmpty()) send(output, trigger)
        }
    }

    private val capabilities = mapOf(
        "wfd_video_formats" to "28 00 02 04 000000A1 00000000 00000000 00 0000 0000 00 none none, " +
            "01 04 000000A1 00000000 00000000 00 0000 0000 00 none none",
        "wfd_audio_codecs" to "LPCM 00000002 00",
        "wfd_client_rtp_ports" to "RTP/AVP/UDP;unicast $port 0 mode=play",
        "wfd_content_protection" to "none",
        "wfd_display_edid" to "none",
        "wfd_coupled_sink" to "none",
        "wfd_uibc_capability" to "none",
        "wfd_connector_type" to "05",
        "wfd_3d_video_formats" to "none",
        "wfd_standby_resume_capability" to "none"
    )

    private fun send(output: OutputStream, method: String) {
        require(pending.isEmpty())
        pending = method
        val target = if (method == "OPTIONS") "*" else url
        val header = when (method) {
            "OPTIONS" -> "Require: org.wfa.wfd1.0"
            "SETUP" -> "Transport: RTP/AVP/UDP;unicast;client_port=$port"
            else -> "Session: $session"
        }
        output.write("$method $target RTSP/1.0\r\nCSeq: ${++sequence}\r\n$header\r\n\r\n".toByteArray())
        output.flush()
    }

    /** One bounded request or response for run, including its parameter body. */
    private class Message(val start: String, val headers: Map<String, String>, val body: String)

    private fun read(input: InputStream): Message? {
        val buffer = ByteArray(65536)
        var n = 0
        while (true) {
            val b = input.read()
            if (b == -1 && n == 0) return null
            require(n < 16384 && (b in 32..126 || b == 13 || b == 10 || b == 9))
            buffer[n++] = b.toByte()
            if (n >= 4 && b == 10 && buffer[n-2].toInt() == 13 &&
                buffer[n-3].toInt() == 10 && buffer[n-4].toInt() == 13) break
        }
        val lines = String(buffer, 0, n-4, Charsets.US_ASCII).split("\r\n")
        require(lines.size in 1..100)
        val headers = mutableMapOf<String, String>()
        for (line in lines.drop(1)) {
            require(':' in line)
            require(headers.put(line.substringBefore(':').lowercase(), line.substringAfter(':').trim()) == null)
        }
        val length = headers["content-length"]?.toInt() ?: 0
        require(length in 0..buffer.size - n)
        java.io.DataInputStream(input).readFully(buffer, 0, length)
        return Message(lines.first(), headers, String(buffer, 0, length, Charsets.US_ASCII))
    }
}

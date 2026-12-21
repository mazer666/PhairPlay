package com.phairplay.miracast

import java.io.DataInputStream

/**
 * Reassembles a video PES from interleaved RTP packets without buffering an entire stream.
 * Call readPacket after consuming the interleaved dollar sign. The callback must
 * consume the reusable Annex B frame synchronously before the next packet.
 */
internal class WfdTransport(private val frame: (ByteArray, Int, Long) -> Unit) {
    private val packet = ByteArray(12 + 7 * 188)
    private val video = ByteArray(1024 * 1024)
    private var used = 0
    private var sequence = -1
    private var continuity = -1
    private var source: Long? = null
    private var timestamp = 0L
    private var pts = 0L

    fun readPacket(input: DataInputStream) {
        val channel = input.readUnsignedByte()
        val length = input.readUnsignedShort()
        require(length in 1..packet.size)
        input.readFully(packet, 0, length)
        if (channel == 1) return // RTCP is not used for playout.
        require(channel == 0 && length >= 200 && (length - 12) % 188 == 0)
        require(byte(0) == 0x80 && byte(1) and 127 == 33)
        val number = word(2)
        require(sequence < 0 || number == sequence)
        sequence = (number + 1) and 65535
        val ssrc = dword(8)
        require(source == null || source == ssrc)
        source = ssrc
        val clock = dword(4)
        require(used == 0 || timestamp == clock)
        timestamp = clock
        for (offset in 12 until length step 188) consumeTs(offset)
        if (byte(1) and 128 != 0) {
            require(used >= 5)
            frame(video, used, pts * 1000 / 90)
            used = 0
        }
    }

    private fun consumeTs(offset: Int) {
        val end = offset + 188
        require(byte(offset) == 0x47 && byte(offset + 1) and 0x80 == 0)
        val pid = word(offset + 1) and 0x1fff
        val flags = byte(offset + 3)
        require(flags and 0xc0 == 0 && flags and 0x30 != 0)
        var cursor = offset + 4
        if (flags and 0x20 != 0) {
            cursor += 1 + byte(cursor)
            require(cursor <= end)
        }
        if (flags and 0x10 == 0) {
            require(cursor == end)
            return
        }
        require(cursor < end)
        // The receiver accepts a fixed AVC PID. PAT, PMT and null packets
        // are never interpreted as media or passed to the decoder.
        if (pid != 0x1011) return
        val count = flags and 15
        require(continuity < 0 || count == continuity)
        continuity = (count + 1) and 15
        if (byte(offset + 1) and 0x40 != 0) {
            require(used == 0 && end - cursor >= 14)
            require(dword(cursor) == 0x1e0L && word(cursor + 4) == 0)
            require(word(cursor + 6) == 0x8080 && byte(cursor + 8) == 5)
            val stamp = cursor + 9
            require(byte(stamp) and 0xf1 == 0x21 && byte(stamp + 2) and 1 == 1 && byte(stamp + 4) and 1 == 1)
            pts = ((byte(stamp).toLong() and 14) shl 29) or
                ((word(stamp + 1).toLong() shr 1) shl 15) or (word(stamp + 3).toLong() shr 1)
            cursor += 14
        } else {
            require(used > 0)
        }
        val size = end - cursor
        require(size in 1..video.size - used)
        packet.copyInto(video, used, cursor, end)
        used += size
    }

    private fun byte(index: Int) = packet[index].toInt() and 255
    private fun word(index: Int) = (byte(index) shl 8) or byte(index + 1)
    private fun dword(index: Int) = (word(index).toLong() shl 16) or word(index + 2).toLong()
}

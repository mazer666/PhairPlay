package com.phairplay.miracast

/**
 * Separates AVC and WFD LPCM without depending on a sender's PID assignments.
 * Feed one RTP datagram at a time with accept. Callbacks borrow the buffers.
 * A missing datagram discards partial pictures until the next random access point.
 */
internal class WfdMux(
    picture: (ByteArray, Int, Long) -> Unit,
    samples: (ByteArray, Int, Long) -> Unit,
    private val lost: () -> Unit
) {
    private val video = Pes(1024 * 1024, picture)
    private val audio = Pes(65536, samples)
    private var next = -1
    private var source: Int? = null

    fun accept(data: ByteArray, length: Int) {
        require(length in 200..minOf(data.size, 1328) && (length - 12) % 188 == 0)
        require(data.u(0) == 128 && data.u(1) and 127 == 33)
        val id = (data.word(8) shl 16) or data.word(10)
        require(source == null || source == id)
        source = id
        val seq = data.word(2)
        if (next >= 0 && next != seq) {
            if ((seq - next) and 65535 > 32767) return
            video.drop()
            audio.drop()
            lost()
        }
        next = (seq + 1) and 65535
        for (offset in 12 until length step 188) consume(data, offset)
    }

    fun finish() = video.emit()

    private fun consume(data: ByteArray, offset: Int) {
        val end = offset + 188
        val flags = data.u(offset + 3)
        require(data.u(offset) == 71 && data.u(offset + 1) and 128 == 0)
        require(flags and 192 == 0 && flags and 48 != 0)
        var start = offset + 4
        if (flags and 32 != 0) start += 1 + data.u(start)
        if (flags and 16 == 0) {
            require(start == end)
            return
        }
        require(start < end)
        val pid = data.word(offset + 1) and 8191
        if (pid !in 16..8190) return
        val first = data.u(offset + 1) and 64 != 0
        // Only bind a PID at a complete PES header. Ignore PSI, PCR and stuffing.
        if (first && end - start >= 14 && data.word(start) == 0 && data.u(start + 2) == 1) {
            when (data.u(start + 3)) {
                in 224..239 -> if (video.pid < 0 && audio.pid != pid) video.pid = pid
                189 -> if (audio.pid < 0 && video.pid != pid) audio.pid = pid
            }
        }
        val stream = when (pid) {
            video.pid -> video
            audio.pid -> audio
            else -> return
        }
        val count = flags and 15
        if (stream.next >= 0 && stream.next != count) {
            stream.drop()
            if (stream === video) lost()
        }
        stream.next = (count + 1) and 15
        if (first) {
            stream.emit()
            require(end - start >= 14 && data.word(start) == 0 && data.u(start + 2) == 1)
            val type = data.u(start + 3)
            require(if (stream === video) type in 224..239 else type == 189)
            val size = data.word(start + 4)
            val extra = data.u(start + 8)
            val timing = data.u(start + 7) shr 6
            require(data.u(start + 6) and 240 == 128 && timing in 2..3)
            require(extra >= (if (timing == 3) 10 else 5) && start + 9 + extra <= end)
            stream.expected = if (size == 0 && stream === video) 0 else
                (size - extra - 3).also { require(it > 0) }
            val p = start + 9
            require(data.u(p) and 241 == (timing shl 4 or 1))
            require(data.u(p+2) and 1 == 1 && data.u(p+4) and 1 == 1)
            stream.pts = (((data.u(p).toLong() and 14) shl 29) or
                ((data.word(p+1).toLong() shr 1) shl 15) or (data.word(p+3).toLong() shr 1)) * 1000 / 90
            start += 9 + extra
        }
        stream.append(data, start, end)
    }

    /** One fixed allocation per track limits peer-controlled memory. Call drop on loss. */
    private class Pes(limit: Int, val deliver: (ByteArray, Int, Long) -> Unit) {
        val bytes = ByteArray(limit)
        var pid = -1
        var next = -1
        var expected = -1
        var pts = 0L
        var used = 0

        fun drop() {
            used = 0
            expected = -1
            next = -1
        }

        fun append(data: ByteArray, start: Int, end: Int) {
            if (expected < 0) return
            require(used + end - start <= if (expected == 0) bytes.size else expected)
            data.copyInto(bytes, used, start, end)
            used += end - start
            if (used == expected && used > 0) emit()
        }

        fun emit() {
            if (used > 0 && (expected == 0 || used == expected)) deliver(bytes, used, pts)
            used = 0
            expected = -1
        }
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 255
    private fun ByteArray.word(i: Int) = (u(i) shl 8) or u(i+1)
}

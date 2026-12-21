package com.phairplay.miracast

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.phairplay.util.Logger
import java.io.Closeable

/** Convert a WFD private stream in place before AudioTrack.write. Each unit is 5 ms. */
internal fun unpackLpcm(bytes: ByteArray, size: Int): Int {
    require(size in 4..bytes.size && bytes[0].toInt() == -96)
    val units = bytes[1].toInt() and 255
    require(units > 0 && size == 4 + units * 960)
    require(bytes[2].toInt() and 7 == 0 && bytes[3].toInt() == 0x11)
    for (i in 4 until size step 2) {
        val high = bytes[i]
        bytes[i] = bytes[i+1]
        bytes[i+1] = high
    }
    return size - 4
}

/**
 * Streams 48 kHz stereo PCM to the Android media output without saving samples.
 * Use play from the RTP thread and close when the peer disconnects.
 */
internal class WfdAudio : Closeable {
    private var track: AudioTrack? = null
    private var written = 0L
    private var firstPts = 0L

    fun play(bytes: ByteArray, size: Int, pts: Long) {
        val length = unpackLpcm(bytes, size)
        val output = track ?: open().also { track = it; firstPts = pts; it.play() }
        // Decoder startup can deliver a burst of queued TS packets. Allow the
        // mixer to drain, but never let a stalled device hold the worker forever.
        val deadline = System.nanoTime() + 50_000_000
        var offset = 0
        while (offset < length) {
            val accepted = output.write(bytes, 4 + offset, length - offset, AudioTrack.WRITE_NON_BLOCKING)
            check(accepted >= 0)
            offset += accepted
            if (System.nanoTime() >= deadline) break
            if (accepted == 0) Thread.sleep(2)
        }
        written += offset / 4
        // Re-anchor after dropped samples or a discontinuity in the source timeline.
        if (kotlin.math.abs(pts - firstPts - written * 1000 / 48) > 100_000) {
            firstPts = pts + length * 1000L / 192 - written * 1000 / 48
        }
    }

    fun displayTime(pts: Long): Long {
        val played = track?.playbackHeadPosition?.toLong()?.and(0xffffffffL) ?: return System.nanoTime()
        val delay = pts - firstPts - played * 1000 / 48
        return System.nanoTime() + delay.coerceIn(0, 100_000) * 1000
    }

    private fun open(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        require(minimum in 1..192000)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(19200, minimum))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
    }

    override fun close() {
        track?.let {
            try {
                Logger.i("WFD audio frames written=$written played=${it.playbackHeadPosition}")
            } finally {
                it.release()
            }
        }
        track = null
    }
}

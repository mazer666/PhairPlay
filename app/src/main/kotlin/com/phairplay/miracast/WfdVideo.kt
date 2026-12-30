package com.phairplay.miracast

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import com.phairplay.airplay.StreamStats
import com.phairplay.media.H264SpsParser
import com.phairplay.util.Logger
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Owns one hardware AVC decoder on the RTSP worker. Feed render from WfdTransport
 * and close on every exit so a disconnected peer cannot retain the TV surface.
 */
internal class WfdVideo(
    private val surfaceProvider: () -> Surface?,
    private val displayTime: ((Long) -> Long)? = null
) : Closeable {
    private var decoder: MediaCodec? = null
    private var output: Surface? = null
    private val info = MediaCodec.BufferInfo()
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var rendered = 0
    private var ended = false

    private var waitingForKey = true
    private var dimensions = 1280 to 720

    fun discontinuity() { waitingForKey = true }

    fun render(bytes: ByteArray, size: Int, pts: Long) {
        val key = validateAccessUnit(bytes, size)
        if (waitingForKey && (!key || sps == null || pps == null)) return
        waitingForKey = false
        if (decoder == null) {
            require(key)
            start()
        }
        val codec = requireNotNull(decoder)
        check(output?.isValid == true && surfaceProvider() === output)
        drain(codec, 0)
        val index = codec.dequeueInputBuffer(50_000)
        check(index >= 0)
        val input = requireNotNull(codec.getInputBuffer(index))
        input.clear()
        require(size <= input.remaining())
        input.put(bytes, 0, size)
        codec.queueInputBuffer(index, 0, size, pts, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        drain(codec, 5_000)
    }

    // This profile uses three- or four-byte Annex B prefixes and a fixed format per session.
    private fun validateAccessUnit(data: ByteArray, size: Int): Boolean {
        require(size in 5..data.size)
        var key = false
        var slice = false
        var position = 0
        var units = 0
        while (position < size) {
            require(++units <= 256 && position + 4 <= size)
            require(data[position].toInt() == 0 && data[position+1].toInt() == 0)
            val prefix = if (data[position+2].toInt() == 1) 3 else 4
            require(position + prefix < size && data[position+prefix-1].toInt() == 1)
            require(prefix == 3 || data[position+2].toInt() == 0)
            val header = data[position + prefix].toInt()
            require(header >= 0)
            var end = position + prefix + 1
            while (end + 2 < size) {
                if (data[end].toInt() == 0 && data[end+1].toInt() == 0 && data[end+2].toInt() == 1) {
                    if (data[end-1].toInt() == 0) end--
                    break
                }
                end++
            }
            if (end + 2 >= size) end = size
            require(end > position + prefix + 1)
            when (header and 31) {
                7, 8 -> {
                    require(end - position <= 4096)
                    val config = data.copyOfRange(position, end)
                    if (header and 31 == 7) {
                        require(sps == null || config.contentEquals(sps))
                        dimensions = requireNotNull(H264SpsParser.parseResolution(config))
                        require(dimensions in setOf(640 to 480, 1280 to 720, 1920 to 1080))
                        sps = config
                        // The display fits the picture into the screen and needs its size.
                        StreamStats.videoWidth = dimensions.first
                        StreamStats.videoHeight = dimensions.second
                    } else {
                        require(pps == null || config.contentEquals(pps))
                        pps = config
                    }
                }
                5 -> { key = true; slice = true }
                1 -> slice = true
                6, 9 -> Unit
                else -> error("Unsupported AVC unit")
            }
            position = end
        }
        require(slice)
        return key
    }

    private fun start() {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, dimensions.first, dimensions.second).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(requireNotNull(sps)))
            setByteBuffer("csd-1", ByteBuffer.wrap(requireNotNull(pps)))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024)
        }
        val hardware = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { codec ->
            !codec.isEncoder && (if (Build.VERSION.SDK_INT >= 29) codec.isHardwareAccelerated
                else listOf("OMX.qcom.", "OMX.Exynos.", "OMX.MTK.", "OMX.amlogic.", "OMX.Nvidia.")
                    .any { codec.name.startsWith(it, ignoreCase = true) }) &&
                codec.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
                codec.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).isFormatSupported(format)
        } ?: error("No hardware AVC decoder")
        // PLAY makes the streaming screen visible asynchronously on the main thread.
        for (attempt in 1..100) {
            output = surfaceProvider()?.takeIf { it.isValid }
            if (output != null) break
            Thread.sleep(20)
        }
        val target = checkNotNull(output)
        val codec = MediaCodec.createByCodecName(hardware.name)
        decoder = codec
        codec.configure(format, target, null, 0)
        codec.start()
        Logger.i("WFD hardware decoder started: ${hardware.name}")
    }

    private fun drain(codec: MediaCodec, timeout: Long) {
        var wait = timeout
        while (true) {
            val index = codec.dequeueOutputBuffer(info, wait)
            wait = 0
            when {
                index >= 0 -> {
                    val display = info.size > 0
                    if (display && displayTime != null) codec.releaseOutputBuffer(index, displayTime.invoke(info.presentationTimeUs))
                    else codec.releaseOutputBuffer(index, display)
                    if (display) rendered++
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        ended = true
                        return
                    }
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = codec.outputFormat
                    require(format.getInteger(MediaFormat.KEY_WIDTH) == dimensions.first &&
                        format.getInteger(MediaFormat.KEY_HEIGHT) == dimensions.second)
                }
                else -> return
            }
        }
    }

    /** Flush delayed pictures on orderly teardown with a finite wait for vendor codecs. */
    fun finish() {
        val codec = decoder ?: return
        drain(codec, 0)
        val index = codec.dequeueInputBuffer(50_000)
        if (index < 0) return
        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        repeat(20) {
            if (ended) return
            drain(codec, 10_000)
        }
    }

    override fun close() {
        val codec = decoder ?: return
        decoder = null
        try {
            codec.stop()
        } finally {
            codec.release()
            output = null
            Logger.i("WFD output buffers sent to surface: $rendered")
        }
    }
}

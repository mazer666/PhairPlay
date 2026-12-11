package com.phairplay.airplay

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.phairplay.airplay.handshake.MirrorPlayoutClock
import com.phairplay.airplay.handshake.MirrorPresentationAction
import com.phairplay.airplay.handshake.MirrorPresentationPolicy
import com.phairplay.diagnostics.ActivityLog
import com.phairplay.diagnostics.Severity
import com.phairplay.util.Logger

/**
 * VideoDecoder — Hardware H.264 video decoder using Android's MediaCodec API.
 *
 * WHY: AirPlay screen mirroring sends video as a stream of H.264-encoded frames.
 * To display these frames on screen, we need to decode the H.264 bitstream.
 * MediaCodec is Android's API to the hardware video decoder (GPU), which is
 * much faster and more power-efficient than any software decoder.
 *
 * HOW: Initialize with a [Surface] (from StreamingScreen) and the codec parameters
 * from the SDP (received in the RTSP ANNOUNCE). Then call [decodeNalUnit] for each
 * video chunk received from the RTP stream. MediaCodec outputs decoded frames directly
 * to the Surface — no intermediate buffer copies.
 *
 * AirPlay video data flow:
 *   RTP packet → RtspHandler strips RTP header → NAL unit bytes → VideoDecoder.decodeNalUnit()
 *   → MediaCodec input buffer → GPU hardware decode → Surface (displayed on TV)
 *
 * Example:
 *   val decoder = VideoDecoder(surface)
 *   decoder.initialize(spsBytes, ppsBytes, width, height)  // call once with SDP params
 *   decoder.decodeNalUnit(nalUnitBytes)                    // call for each video chunk
 *   decoder.release()                                       // call when done
 */
/** Pending-output hint expiry: decoders may hold or drop frames without ever releasing them. */
private const val PENDING_OUTPUT_WINDOW_NANOS = 100_000_000L

class VideoDecoder(
    private val outputSurface: Surface,
    /** Enabled only for AirPlay mirroring; legacy media and ExoPlayer are never paced here. */
    private val stableMirrorPacing: Boolean = false,
    playoutBufferNanos: Long = MirrorPlayoutClock.BUFFER_NANOS,
    /** Monotonic origin produced by MirrorTimestampMapper, or null before the first frame. */
    private val mirrorPresentationOriginNanos: Long? = null,
    /**
     * 3.9: try the Android low-latency key and realtime codec priority before the 3.8 format.
     * Only the experimental "Low-latency decoder" playback profile enables it.
     */
    private val lowLatencyDecoder: Boolean = false,
) {

    // The underlying hardware decoder — null until initialize() is called
    @Volatile private var mediaCodec: MediaCodec? = null
    private var frameCallbackThread: HandlerThread? = null
    private val playoutClock = MirrorPlayoutClock(
        bufferNanos = playoutBufferNanos,
        maximumLeadNanos = 150_000_000L,
    )
    private val outputBufferInfo = MediaCodec.BufferInfo()
    private var inputLossReported = false

    // 3.9: access units queued vs. output buffers released, so the decoder thread knows whether a
    // finished picture may be waiting and should wake sooner. Touched only by the codec owner thread.
    private var queuedInputs = 0L
    private var releasedOutputs = 0L
    private var lastQueuedNanos = 0L

    /**
     * True while an access unit was queued recently and its output has not been released yet.
     * Decoders may hold or drop frames internally, so the hint expires 100 ms after the last input.
     */
    val hasPendingOutput: Boolean
        get() = queuedInputs > releasedOutputs &&
            System.nanoTime() - lastQueuedNanos < PENDING_OUTPUT_WINDOW_NANOS

    // Track whether the decoder has been initialized (to prevent double-init)
    @Volatile
    private var isInitialized = false

    /**
     * False once MediaCodec has thrown (entered an unrecoverable error state). The caller should
     * drop this decoder and create a fresh one — error state cannot be cleared by reconfigure.
     */
    @Volatile
    var isHealthy = true
        private set

    /**
     * Initializes the MediaCodec decoder with the video stream parameters from the SDP.
     *
     * This must be called ONCE before any calls to [decodeNalUnit].
     * The parameters (SPS, PPS, width, height) come from the SDP body of the
     * RTSP ANNOUNCE message.
     *
     * What is SPS/PPS?
     *   H.264 requires two special "configuration" NAL units before the first frame:
     *   - SPS (Sequence Parameter Set): describes the video resolution, profile, level
     *   - PPS (Picture Parameter Set): describes encoding parameters for each frame
     *   MediaCodec needs these to configure the hardware decoder correctly.
     *
     * RULE 5: If initialization fails, the exception propagates to the caller
     * (RtspHandler) which will handle it gracefully (log + return to WAITING state).
     *
     * @param spsBytes  The SPS NAL unit bytes (from SDP "sprop-parameter-sets" field)
     * @param ppsBytes  The PPS NAL unit bytes (from SDP "sprop-parameter-sets" field)
     * @param width     Video width in pixels (from SDP)
     * @param height    Video height in pixels (from SDP)
     */
    fun initialize(spsBytes: ByteArray, ppsBytes: ByteArray, width: Int, height: Int) {
        if (isInitialized) {
            Logger.w("VideoDecoder.initialize() called twice — ignoring second call")
            return
        }

        // Try to extract actual resolution from the SPS NAL unit. The parser can misread some senders'
        // SPS (e.g. iPhone) and return nonsense like 32x87392 — configuring MediaCodec with that wedges
        // the decoder (no input buffers, no frames). Validate the result and fall back to the hint; the
        // hardware decoder reads the true size from the SPS (csd-0) itself and reports it via
        // INFO_OUTPUT_FORMAT_CHANGED, which we use to refine the size for aspect-fit.
        val parsed = Companion.parseSpsResolution(spsBytes)
        val (actualWidth, actualHeight) = parsed?.takeIf { isPlausibleSize(it.first, it.second) } ?: run {
            Logger.w("SPS resolution $parsed implausible/failed — using hint ${width}x${height}")
            Pair(width, height)
        }

        Logger.i("Initializing H.264 decoder: ${actualWidth}x${actualHeight} " +
                 "(hint was ${width}x${height})")

        // Provisional size for StreamingScreen aspect-fit; replaced by the decoder's reported size.
        StreamStats.videoWidth = actualWidth
        StreamStats.videoHeight = actualHeight

        val codec = createConfiguredCodec(spsBytes, ppsBytes, actualWidth, actualHeight)
        // Count actual Surface presentations, not release calls (which may be batched or dropped).
        val callbacks = HandlerThread("HearthFrameStats").also { it.start() }
        frameCallbackThread = callbacks
        codec.setOnFrameRenderedListener({ activeCodec, _, renderNanos ->
            if (mediaCodec === activeCodec) StreamStats.noteFramePresented(renderNanos)
        }, Handler(callbacks.looper))
        codec.start()

        isInitialized = true
        Logger.i("H.264 decoder initialized successfully")
    }

    /**
     * Decodes a single H.264 NAL unit and sends it to the display.
     *
     * A NAL unit (Network Abstraction Layer Unit) is the basic building block of H.264.
     * Each RTP packet from AirPlay contains one or more NAL units.
     * Some NAL units are full frames (IDR frames), others are partial updates.
     *
     * PERFORMANCE: This method runs on the IO coroutine dispatcher (network thread).
     * MediaCodec handles the actual decoding on its own internal thread.
     * The decoded frame appears on the Surface without any UI thread involvement.
     *
     * SECURITY: The caller (RtspHandler) is responsible for validating the byte array
     * length before passing it here.
     *
     * @param nalUnit The raw NAL unit bytes (without the RTP header).
     * @param presentationTimeUs Presentation timestamp in microseconds (for A/V sync).
     */
    fun decodeNalUnit(nalUnit: ByteArray, presentationTimeUs: Long): Boolean {
        val codec = mediaCodec ?: run {
            Logger.w("decodeNalUnit() called but decoder not initialized")
            return false
        }
        if (nalUnit.isEmpty()) return false

        return try {
            // Drain completed outputs first so the decoder can accept another input. In Stable FPS
            // mode, only decoded presentation is paced, using the validated sender/arrival mapping.
            releaseOutputBuffers(codec)

            val inputBufferIndex = DecoderInputPump.acquire(
                dequeue = { waitUs -> codec.dequeueInputBuffer(waitUs) },
                drain = { releaseOutputBuffers(codec) },
            )
            if (inputBufferIndex < 0) {
                // Encoded loss breaks the reference chain. The mirroring queue observes false and
                // waits for the next configured IDR instead of feeding predicted frames blindly.
                if (!inputLossReported) {
                    inputLossReported = true
                    ActivityLog.record(Severity.WARNING, "decoder", "Decoder input stalled; waiting for keyframe")
                }
                false
            } else {
                val inputBuffer = codec.getInputBuffer(inputBufferIndex)!!
                inputBuffer.clear()
                if (nalUnit.size > inputBuffer.remaining()) {
                    // Return the acquired slot before reporting loss; never leak an input buffer.
                    codec.queueInputBuffer(inputBufferIndex, 0, 0, presentationTimeUs, 0)
                    if (!inputLossReported) {
                        inputLossReported = true
                        ActivityLog.record(Severity.WARNING, "decoder", "Video frame exceeds decoder input capacity",
                            details = "frame=${nalUnit.size}B capacity=${inputBuffer.capacity()}B")
                    }
                    return false
                }
                inputBuffer.put(nalUnit)
                codec.queueInputBuffer(
                    inputBufferIndex,
                    0,
                    nalUnit.size,
                    presentationTimeUs,
                    0,
                )
                queuedInputs++
                lastQueuedNanos = System.nanoTime()
                releaseOutputBuffers(codec)
                inputLossReported = false
                true
            }
        } catch (e: IllegalStateException) {
            // MediaCodec is now in the error state and cannot recover — flag for recreation.
            Logger.e("VideoDecoder entered error state — will recreate", e)
            ActivityLog.record(
                Severity.ERROR, "decoder",
                "Video decoder entered an error state",
                details = "Mirroring will rebuild the codec and resume at the next IDR",
                cause = e,
            )
            isHealthy = false
            false
        } catch (e: Exception) {
            Logger.e("Error decoding NAL unit", e)
            false
        }
    }

    /** Drain even when the sender is idle so the final decoded frame cannot wait for another packet. */
    fun drainOutput() {
        val codec = mediaCodec ?: return
        if (!isHealthy) return
        try {
            releaseOutputBuffers(codec)
        } catch (error: Exception) {
            isHealthy = false
            Logger.e("Video output drain failed; rebuild at the next IDR", error)
        }
    }

    /**
     * Releases any decoded output buffers back to MediaCodec and renders them to the Surface.
     *
     * MediaCodec works asynchronously: we put encoded data in input buffers,
     * and decoded frames appear in output buffers. We must release each output
     * buffer back to MediaCodec after rendering, or we'll run out of buffers.
     *
     * render=true: the frame is rendered to the Surface (displayed on TV).
     * render=false: the frame is discarded (used to flush without displaying).
     *
     * @param codec The active MediaCodec instance.
     */
    private fun releaseOutputBuffers(codec: MediaCodec) {
        val bufferInfo = outputBufferInfo
        var outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, 0)

        while (outputBufferIndex >= 0 || outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // The decoder parsed the real size from the SPS — authoritative for aspect-fit.
                publishOutputSize(codec.outputFormat)
            } else {
                releasedOutputs++
                val originNanos = mirrorPresentationOriginNanos
                if (!stableMirrorPacing || originNanos == null) {
                    // Existing mirroring and legacy video render immediately unless Stable FPS was
                    // latched at this mirror session's start.
                    codec.releaseOutputBuffer(outputBufferIndex, true)
                } else {
                    val nowNanos = System.nanoTime()
                    val targetNanos = playoutClock.targetTimeNanos(bufferInfo.presentationTimeUs, nowNanos)
                    // Opt-in pacing bounds future timestamps in the clock, then lets the Surface
                    // schedule output. Never park the codec's sole input/output owner.
                    val decision = MirrorPresentationPolicy.decide(
                        enabled = true,
                        targetTimeNanos = targetNanos,
                        nowNanos = nowNanos,
                        maxLeadNanos = 150_000_000L,
                        maxLatenessNanos = 45_000_000L,
                    )
                    when (decision.action) {
                        MirrorPresentationAction.DROP_STALE -> {
                            codec.releaseOutputBuffer(outputBufferIndex, false)
                            StreamStats.noteMirrorPresentationDropped()
                        }
                        MirrorPresentationAction.SCHEDULE -> {
                            codec.releaseOutputBuffer(outputBufferIndex, decision.renderTimeNanos ?: targetNanos)
                            StreamStats.noteMirrorPresentationScheduled()
                        }
                        MirrorPresentationAction.RENDER_NOW -> {
                            codec.releaseOutputBuffer(outputBufferIndex, true)
                        }
                    }
                }
            }
            outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, 0)
        }
    }

    /**
     * Creates and configures the AVC decoder, trying the steps from [MirrorDecoderTuning].
     *
     * WHY: with the default profile there is exactly one step, the unchanged 3.8 format. With the
     * experimental low-latency profile, each optional key is tried first and dropped if configure()
     * rejects it, ending with the 3.8 format, so a decoder that refuses the keys still starts.
     * Vendor-specific keys are deliberately not used.
     */
    private fun createConfiguredCodec(
        spsBytes: ByteArray,
        ppsBytes: ByteArray,
        width: Int,
        height: Int,
    ): MediaCodec {
        var codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val supportsLowLatency = lowLatencyDecoder &&
            Build.VERSION.SDK_INT >= MirrorDecoderTuning.LOW_LATENCY_MIN_API &&
            supportsLowLatency(codec)
        val steps = MirrorDecoderTuning.configSteps(lowLatencyDecoder, Build.VERSION.SDK_INT, supportsLowLatency)
        for ((index, step) in steps.withIndex()) {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                // Provide SPS and PPS so MediaCodec can configure the hardware decoder.
                setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(spsBytes))  // SPS
                setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(ppsBytes))  // PPS
                // Large photo/video access units must fit one input buffer (BufferOverflow would lose
                // references until an IDR). 3.9 sizes this from the picture instead of a fixed 8 MiB.
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MirrorDecoderTuning.maxInputSizeBytes(width, height))
                // NOTE: do NOT set KEY_MAX_WIDTH/HEIGHT here — this SoC's MStar decoder rejects
                // adaptive playback (BadParameter / buffer-count failures) and produces banding.
                // Resolution changes are handled by recreating the decoder in MirrorStreamServer.
                if (step.lowLatency) setInteger(MirrorDecoderTuning.LOW_LATENCY_KEY, 1)
                if (step.realtimePriority) setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
            try {
                codec.configure(format, outputSurface, null, 0)
                mediaCodec = codec
                // Publish the real codec name (and the 3.9 configuration step) for the overlay.
                StreamStats.decoderName = describeCodec(codec) +
                    if (lowLatencyDecoder) " · ${step.label}" else ""
                if (lowLatencyDecoder) {
                    AirPlayTrace.record("Mirroring: decoder configured with ${step.label}", subsystem = "decoder")
                }
                return codec
            } catch (error: Exception) {
                if (index == steps.lastIndex) {
                    runCatching { codec.release() }
                    throw error
                }
                Logger.w("Decoder configure with ${step.label} failed (${error.javaClass.simpleName}); trying next step")
                // reset() returns the codec to Uninitialized so configure() can be called again; a
                // codec that cannot reset is replaced by a fresh instance.
                try {
                    codec.reset()
                } catch (resetError: Exception) {
                    runCatching { codec.release() }
                    codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                }
            }
        }
        error("No decoder configuration step")
    }

    /** True if [codec] reports FEATURE_LowLatency ("low-latency", API 30+). */
    private fun supportsLowLatency(codec: MediaCodec): Boolean = try {
        codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            .isFeatureSupported(MirrorDecoderTuning.LOW_LATENCY_KEY)
    } catch (error: Exception) {
        false
    }

    /** Codec name plus hardware/software hint, bounded so it fits one overlay line. */
    private fun describeCodec(codec: MediaCodec): String = try {
        val name = codec.name ?: "unknown decoder"
        // MediaCodec#getCodecInfo() (API 21) is the Kotlin `codecInfo` property; `isHardwareAccelerated` is API 29, which is this app's minSdk.
        val hardware = if (codec.codecInfo.isHardwareAccelerated) "hw" else "sw"
        "${name.take(40)} ($hardware)"
    } catch (e: Exception) {
        // Never let cosmetic telemetry break playback startup.
        "decoder (unknown)"
    }

    /** Reads the decoder's true display size (honouring the crop rectangle) for StreamingScreen. */
    private fun publishOutputSize(format: MediaFormat) {
        var w = format.getInteger(MediaFormat.KEY_WIDTH)
        var h = format.getInteger(MediaFormat.KEY_HEIGHT)
        if (format.containsKey("crop-left") && format.containsKey("crop-right")) {
            w = format.getInteger("crop-right") - format.getInteger("crop-left") + 1
            h = format.getInteger("crop-bottom") - format.getInteger("crop-top") + 1
        }
        if (isPlausibleSize(w, h)) {
            AirPlayTrace.record("Mirroring: decoded output size ${w}x$h", subsystem = "decoder")
            StreamStats.videoWidth = w
            StreamStats.videoHeight = h
            Logger.i("Video output size ${w}x$h")
        }
    }

    /**
     * Releases all MediaCodec resources.
     *
     * MUST be called when streaming ends (from AirPlayReceiver.onStreamingStopped()
     * or from onDestroy()). Failing to release MediaCodec causes:
     * - Memory leaks (codec buffers are GPU memory, a scarce resource)
     * - The hardware decoder being unavailable to other apps
     *
     * After release(), call initialize() again before using the decoder.
     */
    fun release() {
        Logger.d("Releasing VideoDecoder")
        try {
            val codec = mediaCodec
            mediaCodec = null // Ignore callbacks queued by the old codec.
            try {
                codec?.stop()
            } finally {
                codec?.release()
            }
        } catch (e: Exception) {
            Logger.e("Error releasing MediaCodec (non-fatal)", e)
        } finally {
            mediaCodec = null
            frameCallbackThread?.quitSafely()
            frameCallbackThread = null
            isInitialized = false
        }
    }

    /** True if (w, h) look like a real video resolution — rejects parser garbage (e.g. 32x87392). */
    private fun isPlausibleSize(w: Int, h: Int): Boolean = w in 64..8192 && h in 64..8192

    companion object {
        // How long to wait for an input buffer before dropping (microseconds).
        // 100ms — generous enough that the decoder rarely has to drop a NAL unit (which would
        // corrupt the stream), while still bounding stall if the codec is truly wedged.

        /**
         * Parses the H.264 SPS NAL unit to extract the actual video resolution.
         *
         * WHY: AirPlay SDP does not include explicit width/height fields.
         * The true resolution is encoded inside the SPS (Sequence Parameter Set) NAL unit
         * as `pic_width_in_mbs_minus1` and `pic_height_in_map_units_minus1`.
         * Each macroblock (MB) is 16×16 pixels.
         *
         * Formula:
         *   width  = (pic_width_in_mbs_minus1  + 1) × 16
         *   height = (pic_height_in_map_units_minus1 + 1) × 16
         *
         * Handles Baseline (66), Main (77), and High profile (100+) SPS formats.
         * Returns null (graceful fallback) if the SPS is too short, malformed, or uses
         * an unsupported bitstream feature.
         *
         * Exposed as `internal` for unit testing without an Android runtime.
         *
         * @param sps The raw SPS NAL unit bytes (first byte is the NAL type, 0x67).
         * @return (width, height) in pixels, or null if parsing fails.
         */
        internal fun parseSpsResolution(sps: ByteArray): Pair<Int, Int>? {
            try {
                val rbsp = spsRbsp(sps) ?: return null
                val reader = SpsBitReader(rbsp, startOffset = 1)  // skip NAL type byte (0x67)

                val profileIdc = reader.readBits(8)
                reader.readBits(8)   // constraint flags + 2 reserved zeros
                reader.readBits(8)   // level_idc
                reader.readUe()      // seq_parameter_set_id

                // Default for Baseline/Main profiles per H.264 spec.
                var chromaFormatIdc = 1
                var separateColorPlaneFlag = 0

                // High-profile and variants have extra fields before the common fields.
                val highProfiles = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)
                if (profileIdc in highProfiles) {
                    chromaFormatIdc = reader.readUe()
                    if (chromaFormatIdc == 3) {
                        separateColorPlaneFlag = reader.readBits(1)  // separate_colour_plane_flag
                    }
                    reader.readUe()     // bit_depth_luma_minus8
                    reader.readUe()     // bit_depth_chroma_minus8
                    reader.readBits(1)  // qpprime_y_zero_transform_bypass_flag
                    if (reader.readBits(1) == 1) {  // seq_scaling_matrix_present_flag
                        val count = if (chromaFormatIdc != 3) 8 else 12
                        repeat(count) {
                            if (reader.readBits(1) == 1) {  // seq_scaling_list_present_flag[i]
                                reader.skipScalingList(if (it < 6) 16 else 64)
                            }
                        }
                    }
                }

                reader.readUe()   // log2_max_frame_num_minus4
                val picOrderCntType = reader.readUe()
                when (picOrderCntType) {
                    0 -> reader.readUe()  // log2_max_pic_order_cnt_lsb_minus4
                    1 -> {
                        reader.readBits(1)  // delta_pic_order_always_zero_flag
                        reader.readSe()     // offset_for_non_ref_pic
                        reader.readSe()     // offset_for_top_to_bottom_field
                        repeat(reader.readUe()) { reader.readSe() }
                    }
                }

                reader.readUe()     // max_num_ref_frames
                reader.readBits(1)  // gaps_in_frame_num_value_allowed_flag

                val picWidthInMbsMinus1 = reader.readUe()
                val picHeightInMapUnitsMinus1 = reader.readUe()
                val frameMbsOnlyFlag = reader.readBits(1)
                if (frameMbsOnlyFlag == 0) {
                    reader.readBits(1)  // mb_adaptive_frame_field_flag
                }
                reader.readBits(1)  // direct_8x8_inference_flag

                var cropLeft = 0
                var cropRight = 0
                var cropTop = 0
                var cropBottom = 0
                if (reader.readBits(1) == 1) {  // frame_cropping_flag
                    cropLeft = reader.readUe()
                    cropRight = reader.readUe()
                    cropTop = reader.readUe()
                    cropBottom = reader.readUe()
                }

                val codedWidth = (picWidthInMbsMinus1 + 1) * 16
                val codedHeight = (picHeightInMapUnitsMinus1 + 1) * 16 * (2 - frameMbsOnlyFlag)

                val chromaArrayType = if (separateColorPlaneFlag == 1) 0 else chromaFormatIdc

                val subWidthC = when (chromaArrayType) {
                    0 -> 1
                    1, 2 -> 2
                    else -> 1
                }
                val subHeightC = when (chromaArrayType) {
                    1 -> 2
                    else -> 1
                }

                val cropUnitX = if (chromaArrayType == 0) 1 else subWidthC
                val cropUnitY = if (chromaArrayType == 0) (2 - frameMbsOnlyFlag) else subHeightC * (2 - frameMbsOnlyFlag)

                val width = codedWidth - (cropLeft + cropRight) * cropUnitX
                val height = codedHeight - (cropTop + cropBottom) * cropUnitY
                if (width <= 0 || height <= 0) return null

                Logger.d("SPS parsed: ${width}x${height} (profile=$profileIdc)")
                return Pair(width, height)

            } catch (e: Exception) {
                Logger.w("SPS resolution parsing failed: ${e.message} — will use hint dimensions")
                return null
            }
        }

        /**
         * Bitstream reader for H.264 NAL units.
         *
         * Reads bits MSB-first and implements unsigned/signed Exp-Golomb coding.
         * Exposed as `internal` for use in tests.
         *
         * @param data        The raw SPS byte array (including NAL type header).
         * @param startOffset Byte offset to start reading from (typically 1 to skip NAL type).
         */
        class SpsBitReader(private val data: ByteArray, startOffset: Int) {
            private var bytePos = startOffset
            private var bitPos  = 7  // MSB first (bit 7 = most significant)

            fun readBit(): Int {
                if (bytePos >= data.size) throw IndexOutOfBoundsException("SPS RBSP underflow")
                val bit = (data[bytePos].toInt() ushr bitPos) and 1
                if (--bitPos < 0) { bitPos = 7; bytePos++ }
                return bit
            }

            fun readBits(n: Int): Int {
                var result = 0
                repeat(n) { result = (result shl 1) or readBit() }
                return result
            }

            /** Reads an unsigned Exp-Golomb code ue(v). */
            fun readUe(): Int {
                var leadingZeros = 0
                while (readBit() == 0) {
                    if (++leadingZeros > 31) throw ArithmeticException("ue(v) overflow")
                }
                // Long arithmetic prevents wraparound; the bound also limits dimensions and loops.
                val value = (1L shl leadingZeros) - 1L + readBits(leadingZeros).toLong()
                if (value > 0xFFFFL) throw ArithmeticException("ue(v) exceeds SPS budget")
                return value.toInt()
            }

            /** Reads a signed Exp-Golomb code se(v). */
            fun readSe(): Int {
                val k = readUe()
                return if (k == 0) 0 else if (k % 2 == 1) (k + 1) / 2 else -(k / 2)
            }

            /** Skips a scaling list of [size] entries (High Profile SPS §7.3.2.1.1.1). */
            fun skipScalingList(size: Int) {
                var lastScale = 8
                var nextScale = 8
                repeat(size) {
                    if (nextScale != 0) {
                        val deltaScale = readSe()
                        nextScale = (lastScale + deltaScale + 256) % 256
                    }
                    lastScale = if (nextScale == 0) lastScale else nextScale
                }
            }
        }
    }
}

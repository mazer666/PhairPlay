package com.phairplay.airplay

/**
 * MirrorDecoderTuning — pure decisions for how the mirroring H.264 decoder is configured (3.9).
 *
 * WHY: [VideoDecoder] talks to MediaCodec, which cannot run in JVM tests. The choices that matter
 * for latency and memory (which optional MediaFormat keys to try, in which order, and how large an
 * input buffer to ask for) live here so they are covered by plain unit tests.
 *
 * HOW:
 *   val steps = MirrorDecoderTuning.configSteps(enabled = true, apiLevel = 34, supportsLowLatency = true)
 *   for (step in steps) { /* build a MediaFormat with step's keys, try configure(), stop on success */ }
 *   val maxInput = MirrorDecoderTuning.maxInputSizeBytes(1920, 1080)
 *
 * The last step is always [ConfigStep.ORIGINAL], the 3.8 keys, so a decoder that rejects every
 * optional key still gets the configuration that is known to work.
 */
internal object MirrorDecoderTuning {

    /** One configure() attempt. Steps are ordered from most to least aggressive. */
    enum class ConfigStep(val lowLatency: Boolean, val realtimePriority: Boolean, val label: String) {
        /** Android 11+ `low-latency` key (only when the codec advertises the feature) + realtime priority. */
        LOW_LATENCY_REALTIME(lowLatency = true, realtimePriority = true, label = "low-latency"),

        /** Realtime decoder priority (`priority` = 0) without the low-latency key. */
        REALTIME(lowLatency = false, realtimePriority = true, label = "realtime priority"),

        /** The 3.8 keys, with only the 3.9 picture-sized input buffer. */
        ORIGINAL(lowLatency = false, realtimePriority = false, label = "standard"),
    }

    /** Android 11 (API 30) introduced MediaFormat.KEY_LOW_LATENCY and FEATURE_LowLatency. */
    const val LOW_LATENCY_MIN_API = 30

    /** String value of MediaFormat.KEY_LOW_LATENCY / CodecCapabilities.FEATURE_LowLatency. */
    const val LOW_LATENCY_KEY = "low-latency"

    private const val MIN_INPUT_BYTES = 2 * 1024 * 1024
    private const val MAX_INPUT_BYTES = 8 * 1024 * 1024

    /**
     * The configure() attempts for one decoder.
     *
     * Disabled (every profile except Low-latency decoder) returns only [ConfigStep.ORIGINAL], so
     * the default path keeps the 3.8 keys. The low-latency key is only tried when the
     * platform has it and the codec itself reports support; it is never forced on a decoder.
     */
    fun configSteps(enabled: Boolean, apiLevel: Int, supportsLowLatency: Boolean): List<ConfigStep> {
        if (!enabled) return listOf(ConfigStep.ORIGINAL)
        return buildList {
            if (apiLevel >= LOW_LATENCY_MIN_API && supportsLowLatency) add(ConfigStep.LOW_LATENCY_REALTIME)
            add(ConfigStep.REALTIME)
            add(ConfigStep.ORIGINAL)
        }
    }

    /**
     * Input buffer size to request with KEY_MAX_INPUT_SIZE.
     *
     * WHY: 3.8 always asked for 8 MiB. Many decoders allocate every input buffer at that size,
     * which costs tens of MB of native memory on the 32-bit build. One uncompressed 4:2:0 picture
     * (w*h*3/2) is far above any realistic mirrored access unit, with a 2 MiB floor for small or
     * unknown sizes and the old 8 MiB as the ceiling. An oversize frame still takes the existing
     * "exceeds decoder input capacity" path, which waits for the next keyframe.
     */
    fun maxInputSizeBytes(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return MAX_INPUT_BYTES
        val picture = width.toLong() * height.toLong() * 3L / 2L
        return picture.coerceIn(MIN_INPUT_BYTES.toLong(), MAX_INPUT_BYTES.toLong()).toInt()
    }

    /**
     * How long the mirror decoder thread waits for the next encoded frame.
     *
     * WHY: decoded output is only released when the thread wakes. With one frame already inside
     * the codec, a 10 ms wait could hold a finished picture back for up to 10 ms. Waking every
     * 2 ms while output is pending bounds that delay; an idle decoder keeps the 10 ms wait.
     */
    fun queueWaitMillis(outputPending: Boolean): Long = if (outputPending) PENDING_WAIT_MILLIS else IDLE_WAIT_MILLIS

    const val PENDING_WAIT_MILLIS = 2L
    const val IDLE_WAIT_MILLIS = 10L
}

package com.phairplay.settings

/** Fixed receiver-side playout targets, not measured end-to-end latency. */
enum class PlaybackProfile(val bufferMillis: Long?, val lowLatencyDecoder: Boolean = false) {
    // Keep the 3.6 immediate presentation path until physical-device acceptance passes.
    LEGACY(null),
    RESPONSIVE(30),
    BALANCED(60),
    STABLE(120),

    // 3.9: immediate presentation like LEGACY, plus the Android low-latency decoder key and
    // realtime codec priority where the TV's decoder accepts them. Experimental until measured.
    LOW_LATENCY(null, lowLatencyDecoder = true);

    companion object {
        fun fromStored(value: String?): PlaybackProfile =
            entries.firstOrNull { it.name == value } ?: LEGACY
    }
}

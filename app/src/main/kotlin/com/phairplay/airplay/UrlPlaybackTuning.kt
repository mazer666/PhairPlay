package com.phairplay.airplay

/**
 * UrlPlaybackTuning — buffer and start-bitrate numbers for URL casting (YouTube, Rumble, Safari
 * video) through Media3 (3.9).
 *
 * WHY: 3.8 used Media3's stock values: a 50 s minimum buffer before loading pauses, and a first
 * bitrate guess sized for phones on mobile data. On a TV that is wired or on home Wi-Fi this
 * starts HLS on a low rendition and steps up slowly. A 15 s floor keeps memory and network use
 * lower between segment loads; the start and rebuffer thresholds stay at Media3's stock values so
 * start-up time does not change; the higher first guess lets the first segments pick a sharper
 * rendition. Adaptive switching still corrects the guess after a few segments.
 *
 * HOW: ExoUrlVideoBackend passes these to DefaultLoadControl.Builder and
 * DefaultBandwidthMeter.Builder. Kept free of Media3 types so JVM tests can check them.
 */
internal object UrlPlaybackTuning {
    const val MIN_BUFFER_MS = 15_000
    const val MAX_BUFFER_MS = 50_000
    const val BUFFER_FOR_PLAYBACK_MS = 1_000
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_000

    /** First bitrate guess on Ethernet, before any segment has been measured. */
    const val INITIAL_BITRATE_ETHERNET = 8_000_000L

    /** First bitrate guess on Wi-Fi, before any segment has been measured. */
    const val INITIAL_BITRATE_WIFI = 5_000_000L
}

package com.phairplay.airplay.handshake

import com.phairplay.airplay.StreamStats
import com.phairplay.util.Logger

/**
 * MirrorPictureConfig — the picture configuration of a mirror session and the decision when
 * the decoder has to be rebuilt for a new picture size.
 *
 * WHY: the sender may change the picture size in the middle of a session — the phone is
 * rotated (issue #30). The size lives in the SPS, and a running MediaCodec never corrects
 * the size of a decoder: it keeps the size of the first configuration it ever saw. The
 * receiver therefore has to recognise the new SPS itself and rebuild the decoder.
 *
 * The class owns the configuration of the session (the SPS and the PPS the decoder runs
 * with) and answers the question "does this frame ask for a new picture size?". The
 * decision itself is pure and lives in [MirrorRotationPlan] — this class only applies it
 * and keeps the diagnostics counters.
 *
 * Example:
 *   val config = MirrorPictureConfig { rebuildDecoder() }
 *   config.configure(configRecordSps, configRecordPps)
 *   config.apply(frame)   // true when the decoder has to be rebuilt
 */
internal class MirrorPictureConfig(
    /**
     * Rebuilds the decoder for the configuration that was just accepted. The class has
     * already stored it in [sps] and [pps] when the callback is called.
     */
    private val rebuild: () -> Unit,
) {
    /** The SPS the running decoder was configured with. */
    var sps: ByteArray? = null
        private set

    /** The PPS the running decoder was configured with. */
    var pps: ByteArray? = null
        private set

    /**
     * Takes over the configuration of a configuration record from the sender.
     *
     * @param newSps the SPS of the record
     * @param newPps the PPS of the record
     */
    fun configure(newSps: ByteArray, newPps: ByteArray) {
        sps = newSps
        pps = newPps
    }

    /**
     * Applies the picture parameters that the sender put into the video stream.
     *
     * A frame that carries no SPS is the normal case and is answered without a log line.
     * A frame that carries an SPS is counted, and a SPS that asks for a new picture size
     * replaces the configuration and asks the caller for a new decoder.
     *
     * @param frame the frame in Annex-B form
     * @return true when the decoder has to be rebuilt
     */
    fun apply(frame: ByteArray): Boolean {
        val plan = MirrorRotationPlan.plan(sps, pps, frame)
        if (!plan.inBandSpsSeen) return false
        StreamStats.videoInBandSps.incrementAndGet()
        if (!plan.reconfigure) {
            Logger.d("Mirror: in-band SPS — ${plan.reason}")
            return false
        }
        val newSps = plan.sps ?: return false
        val newPps = plan.pps ?: return false
        sps = newSps
        pps = newPps
        StreamStats.videoSpsChanges.incrementAndGet()
        Logger.i("Mirror: the sender changed the picture size to ${plan.width}x${plan.height} — " +
            plan.reason)
        rebuild()
        return true
    }
}

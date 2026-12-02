package com.phairplay.airplay.handshake

import com.phairplay.airplay.H264NalScanner
import com.phairplay.airplay.H264SpsParser

/**
 * MirrorRotationPlan — decides whether the mirrored stream has to be reconfigured.
 *
 * WHY: the receiver advertises the AirPlay feature bit "Screen Rotate" (see
 * [com.phairplay.airplay.handshake.InfoResponder] and TECHNICAL_SPEC.md §8), so the sender
 * may rotate the picture in the middle of a session. The sender then encodes with a new
 * picture size — and it announces that size in exactly one place: the SPS.
 *
 * The receiver has two ways to learn about a new size:
 *
 *  1. A new configuration record (payload type 1) — the path that already exists.
 *  2. An SPS *inside* the video payload, in front of the next IDR — the "in band" path.
 *
 * Only the first path was implemented, and MediaCodec never corrects the picture size of
 * a running decoder: it reports the size of the first configuration it ever saw. A stream
 * that rotates therefore keeps the old size until the session ends (issue #30).
 *
 * The decision is a pure function of the current configuration and the frame, so that it
 * can be tested on a plain JVM without a decoder and without a device.
 *
 * Example:
 *   val plan = MirrorRotationPlan.plan(lastSps, lastPps, frame)
 *   if (plan.reconfigure) {
 *       rebuildDecoder(plan.sps, plan.pps)
 *   }
 */
internal object MirrorRotationPlan {

    /**
     * What the receiver does with a frame that carries an SPS.
     */
    enum class Action {
        /** Keep the running decoder — the frame does not change the picture size. */
        KEEP,

        /** Rebuild the decoder — the sender changed the picture size (the phone was rotated). */
        RECONFIGURE,
    }

    /**
     * The outcome of the decision: what to do, with the data the caller needs for the
     * rebuild and the reason for the diagnostics log.
     *
     * @param action        what the receiver has to do
     * @param sps           the new SPS (with its NAL header) when a rebuild is needed
     * @param pps           the PPS to use with it — the in-band one or the cached one
     * @param width         the new picture width in pixels
     * @param height        the new picture height in pixels
     * @param inBandSpsSeen true when the frame carried an SPS at all — the diagnostic
     *                      counter counts the frames that carried one, also when the
     *                      size did not change
     * @param reason        a short, human-readable explanation for the log
     */
    data class Plan(
        val action: Action,
        val sps: ByteArray? = null,
        val pps: ByteArray? = null,
        val width: Int = 0,
        val height: Int = 0,
        val inBandSpsSeen: Boolean = false,
        val reason: String,
    ) {
        /** True when the decoder has to be rebuilt for a new picture size. */
        val reconfigure: Boolean get() = action == Action.RECONFIGURE
    }

    /**
     * Decides what to do with [frame] when the decoder currently runs with
     * [currentSps] / [currentPps].
     *
     * The rules, in the order they are applied:
     *
     *  1. No SPS in the frame → keep the decoder. Most frames carry none.
     *  2. The in-band SPS is the one the decoder already runs with → keep it.
     *  3. The in-band SPS cannot be parsed → keep it. A broken SPS must never take the
     *     picture down; the sender repeats it in the next keyframe.
     *  4. The picture size is unchanged → keep the decoder. The SPS may differ in a
     *     parameter that does not concern the size (a level, a colour space).
     *  5. The picture size changed → reconfigure, but only with a PPS. A decoder without
     *     a PPS shows nothing at all, so a missing PPS keeps the old decoder alive.
     *
     * @param currentSps the SPS the running decoder was configured with (null if there is none)
     * @param currentPps the PPS the running decoder was configured with (null if there is none)
     * @param frame      the decoded frame in Annex-B form
     */
    fun plan(currentSps: ByteArray?, currentPps: ByteArray?, frame: ByteArray): Plan {
        val inBandSps = H264NalScanner.findNal(frame, H264NalScanner.NAL_SPS)
            ?: return Plan(Action.KEEP, reason = "the frame carries no SPS")
        if (currentSps == null) {
            return Plan(Action.KEEP, inBandSpsSeen = true, reason = "no configuration yet")
        }
        if (inBandSps.contentEquals(currentSps)) {
            return Plan(Action.KEEP, inBandSpsSeen = true, reason = "the in-band SPS is the configured one")
        }
        val newSize = H264SpsParser.parseResolution(inBandSps)
            ?: return Plan(Action.KEEP, inBandSpsSeen = true, reason = "the in-band SPS is not parsable")
        val oldSize = H264SpsParser.parseResolution(currentSps)
        if (oldSize != null && oldSize == newSize) {
            return Plan(
                Action.KEEP,
                inBandSpsSeen = true,
                reason = "the picture size is unchanged (${newSize.first}x${newSize.second})",
            )
        }
        val pps = H264NalScanner.findNal(frame, H264NalScanner.NAL_PPS) ?: currentPps
            ?: return Plan(
                Action.KEEP,
                inBandSpsSeen = true,
                reason = "the picture size changed, but no PPS is available — keeping the decoder",
            )
        val oldText = oldSize?.let { "${it.first}x${it.second}" } ?: "unknown"
        return Plan(
            action = Action.RECONFIGURE,
            sps = inBandSps,
            pps = pps,
            width = newSize.first,
            height = newSize.second,
            inBandSpsSeen = true,
            reason = "the picture size changed from $oldText to ${newSize.first}x${newSize.second}",
        )
    }
}

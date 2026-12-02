package com.phairplay.airplay.handshake

import com.phairplay.airplay.SpsTestData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MirrorRotationPlanTest — proves that the receiver recognises the rotation of the sender.
 *
 * WHY: the receiver advertises the AirPlay feature bit "Screen Rotate", so the sender may
 * turn the picture in the middle of a session (issue #30). The new picture size is only
 * visible in the SPS — and a running MediaCodec never corrects its size. The decision
 * whether the decoder has to be rebuilt therefore has to be right, and it has to be safe:
 * a rebuild without a PPS would show a black picture.
 */
class MirrorRotationPlanTest {

    /** 1920x1080 — the phone lies sideways. */
    private val landscapeSps = SpsTestData.buildBaselineSps(66, 30, 119, 67, cropBottom = 4)

    /** 1080x1920 — the phone stands upright. */
    private val portraitSps = SpsTestData.buildBaselineSps(66, 30, 68, 120, cropRight = 12, cropBottom = 8)

    /** The same size as [landscapeSps], but a different level — the bytes differ. */
    private val landscapeSpsOtherLevel =
        SpsTestData.buildBaselineSps(66, 31, 119, 67, cropBottom = 4)

    private val pps = byteArrayOf(0x68.toByte(), 0xCE.toByte(), 0x3C, 0x80.toByte())

    private val idr = byteArrayOf(0x65.toByte(), 0x11, 0x22)

    /** Builds an Annex-B frame: a start code in front of every unit. */
    private fun frame(vararg units: ByteArray): ByteArray {
        val out = mutableListOf<Byte>()
        for (unit in units) {
            out.addAll(byteArrayOf(0, 0, 0, 1).toList())
            out.addAll(unit.toList())
        }
        return out.toByteArray()
    }

    @Test fun `a frame without an SPS keeps the decoder`() {
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(idr))
        assertEquals(MirrorRotationPlan.Action.KEEP, plan.action)
        assertFalse(plan.reconfigure)
        assertFalse(plan.inBandSpsSeen)
    }

    @Test fun `the configured SPS keeps the decoder`() {
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(landscapeSps))
        assertEquals(MirrorRotationPlan.Action.KEEP, plan.action)
        assertTrue(plan.inBandSpsSeen)
    }

    @Test fun `a rotated picture reconfigures the decoder`() {
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(portraitSps, pps))
        assertEquals(MirrorRotationPlan.Action.RECONFIGURE, plan.action)
        assertTrue(plan.reconfigure)
        assertEquals(1080, plan.width)
        assertEquals(1920, plan.height)
        assertArrayEquals(portraitSps, plan.sps)
        assertArrayEquals(pps, plan.pps)
    }

    @Test fun `a rotated picture uses the cached PPS when the frame carries none`() {
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(portraitSps))
        assertEquals(MirrorRotationPlan.Action.RECONFIGURE, plan.action)
        assertArrayEquals(pps, plan.pps)
    }

    @Test fun `a rotated picture without any PPS keeps the decoder`() {
        // A decoder without a PPS shows nothing at all — the old decoder stays alive.
        val plan = MirrorRotationPlan.plan(landscapeSps, null, frame(portraitSps))
        assertEquals(MirrorRotationPlan.Action.KEEP, plan.action)
        assertTrue(plan.inBandSpsSeen)
        assertTrue(plan.reason.contains("PPS"))
    }

    @Test fun `an SPS with the same size keeps the decoder`() {
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(landscapeSpsOtherLevel))
        assertEquals(MirrorRotationPlan.Action.KEEP, plan.action)
        assertTrue(plan.reason.contains("unchanged"))
    }

    @Test fun `an unparsable SPS keeps the decoder`() {
        val broken = byteArrayOf(0x67.toByte(), 0x00)
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(broken))
        assertEquals(MirrorRotationPlan.Action.KEEP, plan.action)
        assertNull(plan.sps)
    }

    @Test fun `without a configuration nothing is reconfigured`() {
        val plan = MirrorRotationPlan.plan(null, null, frame(portraitSps, pps))
        assertEquals(MirrorRotationPlan.Action.KEEP, plan.action)
        assertTrue(plan.inBandSpsSeen)
        assertNull(plan.sps)
    }

    @Test fun `the reason names the old and the new size`() {
        val plan = MirrorRotationPlan.plan(landscapeSps, pps, frame(portraitSps, pps))
        assertTrue(plan.reason.contains("1920x1080"))
        assertTrue(plan.reason.contains("1080x1920"))
    }
}

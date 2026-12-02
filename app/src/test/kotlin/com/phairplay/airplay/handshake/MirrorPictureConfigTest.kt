package com.phairplay.airplay.handshake

import com.phairplay.airplay.SpsTestData
import com.phairplay.airplay.StreamStats
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * MirrorPictureConfigTest — proves that the receiver takes over the picture configuration
 * of the sender and asks for a new decoder when the picture size changes.
 *
 * WHY: the rotation of the sender (issue #30) announces the new picture size in the SPS of
 * the next keyframe. Without the takeover the decoder would keep the old size and the
 * picture would stay stretched.
 */
class MirrorPictureConfigTest {

    /** 1920x1080 — the phone lies sideways. */
    private val landscapeSps = SpsTestData.buildBaselineSps(66, 30, 119, 67, cropBottom = 4)

    /** 1080x1920 — the phone stands upright. */
    private val portraitSps = SpsTestData.buildBaselineSps(66, 30, 68, 120, cropRight = 12, cropBottom = 8)

    private val pps = byteArrayOf(0x68.toByte(), 0xCE.toByte(), 0x3C, 0x80.toByte())

    private val idr = byteArrayOf(0x65.toByte(), 0x11, 0x22)

    private var rebuilds = 0

    private lateinit var config: MirrorPictureConfig

    @Before fun setUp() {
        StreamStats.resetVideo()
        rebuilds = 0
        config = MirrorPictureConfig { rebuilds++ }
        config.configure(landscapeSps, pps)
    }

    /** Builds an Annex-B frame: a start code in front of every unit. */
    private fun frame(vararg units: ByteArray): ByteArray {
        val out = mutableListOf<Byte>()
        for (unit in units) {
            out.addAll(byteArrayOf(0, 0, 0, 1).toList())
            out.addAll(unit.toList())
        }
        return out.toByteArray()
    }

    @Test fun `a frame without an SPS changes nothing`() {
        assertFalse(config.apply(frame(idr)))
        assertEquals(0, rebuilds)
        assertArrayEquals(landscapeSps, config.sps)
    }

    @Test fun `a new picture size asks for a new decoder`() {
        assertTrue(config.apply(frame(portraitSps, pps)))
        assertEquals(1, rebuilds)
        assertArrayEquals(portraitSps, config.sps)
        assertArrayEquals(pps, config.pps)
    }

    @Test fun `the counters count the frames with an SPS and the size changes`() {
        config.apply(frame(portraitSps, pps))
        assertEquals(1L, StreamStats.videoInBandSps.get())
        assertEquals(1L, StreamStats.videoSpsChanges.get())
    }

    @Test fun `a second frame with the same SPS asks for no new decoder`() {
        assertTrue(config.apply(frame(portraitSps, pps)))
        assertFalse(config.apply(frame(portraitSps, pps)))
        assertEquals(1, rebuilds)
    }
}

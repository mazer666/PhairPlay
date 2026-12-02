package com.phairplay.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * H264NalScannerTest — proves that the receiver finds the picture parameters inside the
 * Annex-B stream of the mirror.
 *
 * WHY: when the sender rotates the phone (issue #30), it announces the new picture size in
 * the SPS of the next keyframe. A scanner that misses that SPS leaves the receiver with the
 * old size — the picture stays stretched and the rotation looks like a bug in the app.
 */
class H264NalScannerTest {

    private val startCode3 = byteArrayOf(0, 0, 1)
    private val startCode4 = byteArrayOf(0, 0, 0, 1)

    /** Builds a NAL unit: the header byte plus the payload. */
    private fun nal(header: Int, vararg payload: Int): ByteArray =
        byteArrayOf(header.toByte()) + payload.map { it.toByte() }.toByteArray()

    /** Builds an Annex-B stream: a four-byte start code in front of every unit. */
    private fun annexB(vararg units: ByteArray): ByteArray {
        val out = mutableListOf<Byte>()
        for (unit in units) {
            out.addAll(startCode4.toList())
            out.addAll(unit.toList())
        }
        return out.toByteArray()
    }

    @Test fun `finds the SPS behind a four byte start code`() {
        val sps = nal(0x67, 0x42, 0x00, 0x1E)
        assertArrayEquals(sps, H264NalScanner.findNal(annexB(sps), H264NalScanner.NAL_SPS))
    }

    @Test fun `finds the SPS behind a three byte start code`() {
        val sps = nal(0x67, 0x42)
        assertArrayEquals(sps, H264NalScanner.findNal(startCode3 + sps, H264NalScanner.NAL_SPS))
    }

    @Test fun `finds the PPS of a frame that carries SPS, PPS and IDR`() {
        val sps = nal(0x67, 0x42)
        val pps = nal(0x68, 0xCE.toInt(), 0x3C, 0x80)
        val frame = annexB(sps, pps, nal(0x65, 0x11, 0x22))
        assertArrayEquals(sps, H264NalScanner.findNal(frame, H264NalScanner.NAL_SPS))
        assertArrayEquals(pps, H264NalScanner.findNal(frame, H264NalScanner.NAL_PPS))
    }

    @Test fun `returns null when the stream carries no SPS`() {
        val frame = annexB(nal(0x65, 0x11), nal(0x41, 0x22))
        assertNull(H264NalScanner.findNal(frame, H264NalScanner.NAL_SPS))
    }

    @Test fun `returns the unit including its NAL header`() {
        // The decoder needs the header byte: csd-0 / csd-1 and the SPS parser read it.
        val sps = nal(0x67, 0x42)
        val found = H264NalScanner.findNal(annexB(sps), H264NalScanner.NAL_SPS)
        assertEquals(0x67, found!![0].toInt() and 0xFF)
        assertEquals(2, found.size)
    }

    @Test fun `does not read the NAL header from the middle of a start code`() {
        // 00 00 00 01 contains 00 00 01 — the header must be read behind the whole code.
        val sps = nal(0x67, 0x11)
        val found = H264NalScanner.findNal(annexB(sps), H264NalScanner.NAL_SPS)
        assertArrayEquals(sps, found)
    }

    @Test fun `finds the IDR of a keyframe`() {
        val frame = annexB(nal(0x67, 1), nal(0x68, 2), nal(0x65, 3, 4))
        assertTrue(H264NalScanner.containsNal(frame, H264NalScanner.NAL_SLICE_IDR))
        assertTrue(H264NalScanner.containsNal(frame, H264NalScanner.NAL_SPS))
        assertTrue(H264NalScanner.containsNal(frame, H264NalScanner.NAL_PPS))
        // NAL type 9 (access unit delimiter) is not in the frame.
        assertFalse(H264NalScanner.containsNal(frame, 9))
    }

    @Test fun `a frame without an IDR is no resync point`() {
        val frame = annexB(nal(0x67, 1), nal(0x68, 2), nal(0x41, 3))
        assertFalse(H264NalScanner.containsNal(frame, H264NalScanner.NAL_SLICE_IDR))
    }

    @Test fun `an empty stream carries nothing`() {
        assertNull(H264NalScanner.findNal(ByteArray(0), H264NalScanner.NAL_SPS))
        assertFalse(H264NalScanner.containsNal(ByteArray(0), H264NalScanner.NAL_SLICE_IDR))
    }

    @Test fun `a start code without a payload carries nothing`() {
        assertNull(H264NalScanner.findNal(startCode4, H264NalScanner.NAL_SPS))
    }

    @Test fun `lists the NAL types in the order of the stream`() {
        val frame = annexB(nal(0x67, 1), nal(0x68, 2), nal(0x65, 3))
        assertEquals(listOf(7, 8, 5), H264NalScanner.nalTypes(frame))
    }

    @Test fun `finds every SPS of a stream that carries two`() {
        val first = nal(0x67, 0x01)
        val second = nal(0x67, 0x02)
        val found = H264NalScanner.findNals(annexB(first, second), H264NalScanner.NAL_SPS)
        assertEquals(2, found.size)
        assertArrayEquals(first, found[0])
        assertArrayEquals(second, found[1])
    }
}

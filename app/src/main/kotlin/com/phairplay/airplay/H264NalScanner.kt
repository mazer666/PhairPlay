package com.phairplay.airplay

/**
 * H264NalScanner — finds the NAL units inside an Annex-B byte stream.
 *
 * WHY: the mirrored video arrives as Annex-B — a start code in front of every NAL unit.
 * The receiver has to look inside the stream for two reasons:
 *
 *  1. The picture parameters (SPS/PPS) may travel *in band* — inside the video payload
 *     instead of in the separate configuration record. A decoder that was configured for
 *     the first configuration then works with parameters the sender no longer uses.
 *  2. When the sender changes the picture size in the middle of a session — the phone is
 *     rotated (issue #30) — the new size is only visible in the SPS. MediaCodec reports
 *     the size of the *first* configuration it ever saw and never corrects it, so the
 *     receiver has to notice the change itself and rebuild the decoder for it.
 *
 * The scanner has no Android dependency on purpose: the rotation logic must be testable
 * on a plain JVM, and the frame data comes from the network, so it is treated as
 * untrusted input and every access is bounds-checked.
 *
 * Example:
 *   val sps = H264NalScanner.findNal(frame, H264NalScanner.NAL_SPS)
 *   val pps = H264NalScanner.findNal(frame, H264NalScanner.NAL_PPS)
 *
 * @see com.phairplay.airplay.handshake.MirrorRotationPlan
 */
internal object H264NalScanner {

    /** NAL type of an IDR slice — the resync point of the stream. */
    const val NAL_SLICE_IDR = 5

    /** NAL type of the sequence parameter set — the picture size lives here. */
    const val NAL_SPS = 7

    /** NAL type of the picture parameter set. */
    const val NAL_PPS = 8

    /**
     * Returns the first NAL unit of [nalType] — **including its one-byte NAL header**,
     * exactly as the configuration record delivers it — or null when the stream carries
     * none.
     *
     * The header byte is part of the result on purpose: the decoder expects the SPS/PPS
     * with their header (csd-0 / csd-1), and the SPS parser reads the profile and the
     * geometry behind it.
     *
     * @param annexB  the Annex-B stream (a start code in front of every NAL unit)
     * @param nalType the NAL type to look for, e.g. [NAL_SPS]
     */
    fun findNal(annexB: ByteArray, nalType: Int): ByteArray? =
        findNals(annexB, nalType).firstOrNull()

    /**
     * True when the stream carries a NAL unit of [nalType] — without copying the unit.
     *
     * This is the variant for the hot path: the receiver looks for the resync point of
     * every single frame, and a copy of the unit would be thrown away right away.
     *
     * @param annexB  the Annex-B stream
     * @param nalType the NAL type to look for
     */
    fun containsNal(annexB: ByteArray, nalType: Int): Boolean {
        var index = 0
        while (index + 2 < annexB.size) {
            val startLength = startCodeLengthAt(annexB, index)
            if (startLength == 0) {
                index++
                continue
            }
            val header = index + startLength
            if (header >= annexB.size) return false
            if ((annexB[header].toInt() and 0x1F) == nalType) return true
            index = header
        }
        return false
    }

    /**
     * Returns every NAL unit of [nalType], in the order of the stream.
     *
     * @param annexB  the Annex-B stream
     * @param nalType the NAL type to look for
     */
    fun findNals(annexB: ByteArray, nalType: Int): List<ByteArray> {
        val found = mutableListOf<ByteArray>()
        var index = 0
        while (index + 2 < annexB.size) {
            val startLength = startCodeLengthAt(annexB, index)
            if (startLength == 0) {
                index++
                continue
            }
            val header = index + startLength
            if (header >= annexB.size) break
            val end = nextStartCode(annexB, header + 1)
            if ((annexB[header].toInt() and 0x1F) == nalType) {
                found.add(annexB.copyOfRange(header, end))
            }
            index = end            // continue behind the unit we just skipped
        }
        return found
    }

    /**
     * Returns the NAL types of the stream, in order — used by the diagnostics log to show
     * what a frame actually carried.
     *
     * @param annexB the Annex-B stream
     */
    fun nalTypes(annexB: ByteArray): List<Int> {
        val types = mutableListOf<Int>()
        var index = 0
        while (index + 2 < annexB.size) {
            val startLength = startCodeLengthAt(annexB, index)
            if (startLength == 0) {
                index++
                continue
            }
            val header = index + startLength
            if (header >= annexB.size) break
            val end = nextStartCode(annexB, header + 1)
            types.add(annexB[header].toInt() and 0x1F)
            index = end
        }
        return types
    }

    /**
     * Length of the Annex-B start code at [index] — 4 bytes (00 00 00 01), 3 bytes
     * (00 00 01) or 0 when there is no start code at that position.
     *
     * The 4-byte form is checked first: a 4-byte start code also contains a 3-byte start
     * code one byte later, and the caller must not read the NAL header from the middle of
     * a start code.
     */
    private fun startCodeLengthAt(data: ByteArray, index: Int): Int {
        if (index + 3 < data.size &&
            data[index] == 0.toByte() && data[index + 1] == 0.toByte() &&
            data[index + 2] == 0.toByte() && data[index + 3] == 1.toByte()
        ) return 4
        if (index + 2 < data.size &&
            data[index] == 0.toByte() && data[index + 1] == 0.toByte() &&
            data[index + 2] == 1.toByte()
        ) return 3
        return 0
    }

    /**
     * Index of the next start code at or after [from] — the end of the NAL unit that starts
     * before it. Returns the size of the data when there is no further start code.
     */
    private fun nextStartCode(data: ByteArray, from: Int): Int {
        var index = from
        while (index + 2 < data.size) {
            if (startCodeLengthAt(data, index) > 0) return index
            index++
        }
        return data.size
    }
}

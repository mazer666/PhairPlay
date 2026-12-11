package com.phairplay.airplay

import com.phairplay.util.Logger

/**
 * VideoDecoder stub for JVM test compilation.
 *
 * The real VideoDecoder depends on android.media.MediaCodec, android.media.MediaFormat,
 * and android.view.Surface — none of which can run in a plain JVM test.
 *
 * This stub exposes only the pure-logic members needed by VideoDecoderSpsTest:
 * - VideoDecoder.parseSpsResolution (companion-object function)
 * - VideoDecoder.Companion.SpsBitReader (nested class, matching production API)
 *
 * Instance methods are no-ops because no JVM test exercises the hardware-decode path.
 */
@Suppress("UNUSED_PARAMETER")
class VideoDecoder(
    outputSurface: Any?,
    stableMirrorPacing: Boolean = false,
    playoutBufferNanos: Long = 60_000_000L,
    mirrorPresentationOriginNanos: Long? = null,
    lowLatencyDecoder: Boolean = false,
) {

    // Matches the real 3.9 VideoDecoder API used by MirrorStreamServer's adaptive queue wait.
    val hasPendingOutput: Boolean = false

    // Matches the real VideoDecoder API used by MirrorStreamServer (self-heal flag).
    var isHealthy = true

    fun initialize(sps: ByteArray, pps: ByteArray, width: Int, height: Int) {}
    fun decodeNalUnit(nalUnit: ByteArray, presentationTimeUs: Long = 0L): Boolean = true
    fun drainOutput() {}
    fun release() {}

    companion object {
        /**
         * Parses the H.264 SPS NAL unit to extract the actual video resolution.
         * Pure bit-manipulation; no Android API calls.
         */
        fun parseSpsResolution(sps: ByteArray): Pair<Int, Int>? {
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

                val highProfiles = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)
                if (profileIdc in highProfiles) {
                    chromaFormatIdc = reader.readUe()
                    if (chromaFormatIdc == 3) {
                        separateColorPlaneFlag = reader.readBits(1)
                    }
                    reader.readUe()
                    reader.readUe()
                    reader.readBits(1)
                    if (reader.readBits(1) == 1) {
                        val count = if (chromaFormatIdc != 3) 8 else 12
                        repeat(count) {
                            if (reader.readBits(1) == 1) reader.skipScalingList(if (it < 6) 16 else 64)
                        }
                    }
                }

                reader.readUe()
                val picOrderCntType = reader.readUe()
                when (picOrderCntType) {
                    0 -> reader.readUe()
                    1 -> {
                        reader.readBits(1)
                        reader.readSe()
                        reader.readSe()
                        repeat(reader.readUe()) { reader.readSe() }
                    }
                }

                reader.readUe()
                reader.readBits(1)

                val picWidthInMbsMinus1 = reader.readUe()
                val picHeightInMapUnitsMinus1 = reader.readUe()
                val frameMbsOnlyFlag = reader.readBits(1)
                if (frameMbsOnlyFlag == 0) {
                    reader.readBits(1)
                }
                reader.readBits(1)

                var cropLeft = 0
                var cropRight = 0
                var cropTop = 0
                var cropBottom = 0
                if (reader.readBits(1) == 1) {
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
         * Bitstream reader for H.264 NAL units. Pure bit-manipulation; no Android APIs.
         *
         * Kept as a companion-object nested class to match the production API used by tests.
         */
        class SpsBitReader(private val data: ByteArray, startOffset: Int) {
            private var bytePos = startOffset
            private var bitPos = 7  // MSB first

            fun readBit(): Int {
                if (bytePos >= data.size) throw IndexOutOfBoundsException("SPS RBSP underflow")
                val bit = (data[bytePos].toInt() ushr bitPos) and 1
                if (--bitPos < 0) {
                    bitPos = 7
                    bytePos++
                }
                return bit
            }

            fun readBits(n: Int): Int {
                var result = 0
                repeat(n) { result = (result shl 1) or readBit() }
                return result
            }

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

            fun readSe(): Int {
                val k = readUe()
                return if (k == 0) 0 else if (k % 2 == 1) (k + 1) / 2 else -(k / 2)
            }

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

package com.phairplay.miracast

import java.io.DataInputStream
import java.io.EOFException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Exercises packet boundaries before Android sees any codec input.
 * Run with ./gradlew :test-runner:test --tests '*WfdTransportTest'.
 */
class WfdTransportTest {
    private fun packet(number: Int, first: Boolean, last: Boolean): ByteArray {
        val bytes = ByteArray(203)
        byteArrayOf(0, 0, 200.toByte(), 0x80.toByte(), (if (last) 161 else 33).toByte(),
            (number shr 8).toByte(), number.toByte()).copyInto(bytes)
        byteArrayOf(0x47, (if (first) 0x50 else 0x10).toByte(), 0x11,
            (0x10 or (number and 15)).toByte()).copyInto(bytes, 15)
        if (first) byteArrayOf(0, 0, 1, 0xe0.toByte(), 0, 0, 0x80.toByte(), 0x80.toByte(),
            5, 0x21, 0, 1, 0, 1, 0, 0, 0, 1, 0x65).copyInto(bytes, 19)
        return bytes
    }

    private fun WfdTransport.feed(bytes: ByteArray) = readPacket(DataInputStream(bytes.inputStream()))

    @Test fun assemblesAcrossSequenceWrapAndResetsAfterMarker() {
        val sizes = mutableListOf<Int>()
        val stream = WfdTransport { bytes, size, pts ->
            assertEquals(0L, pts)
            assertEquals(0x65, bytes[4].toInt())
            sizes.add(size)
        }
        stream.feed(packet(65535, true, false))
        assertEquals(0, sizes.size)
        stream.feed(packet(0, false, true))
        stream.feed(packet(1, true, true))
        assertEquals(listOf(354, 170), sizes)
    }

    @Test fun rejectsMalformedAndTruncatedInput() {
        val stream = WfdTransport { _, _, _ -> error("Malformed frame delivered") }
        assertThrows(EOFException::class.java) { stream.feed(packet(0, true, true).copyOf(40)) }
        for (index in listOf(0, 1, 3, 4, 15, 18, 22, 27, 28)) {
            val bytes = packet(0, true, true)
            bytes[index] = 0xff.toByte()
            assertThrows(IllegalArgumentException::class.java) {
                WfdTransport { _, _, _ -> error("Malformed frame delivered") }.feed(bytes)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            stream.feed(packet(0, true, true).apply { this[18] = 0x30; this[19] = 0xff.toByte() })
        }
    }

    @Test fun rejectsLostPacketsAndUnboundedPes() {
        val stream = WfdTransport { _, _, _ -> error("Incomplete frame delivered") }
        stream.feed(packet(0, true, false))
        assertThrows(IllegalArgumentException::class.java) { stream.feed(packet(2, false, true)) }
        assertThrows(IllegalArgumentException::class.java) {
            for (number in 1..5800) stream.feed(packet(number, false, false))
        }
    }
}

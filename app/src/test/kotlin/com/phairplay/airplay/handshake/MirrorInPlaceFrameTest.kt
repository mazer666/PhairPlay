package com.phairplay.airplay.handshake

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 3.9 decrypts and converts mirror frames inside the reader's own payload array. These tests pin
 * that the in-place path produces byte-for-byte what the 3.8 copying path produced, and rejects
 * exactly the same malformed payloads without touching them.
 */
class MirrorInPlaceFrameTest {
    private val aesKey = ByteArray(16) { it.toByte() }
    private val ecdh = ByteArray(32) { (it * 7).toByte() }

    private fun avcc(vararg nals: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (nal in nals) {
            out.write(byteArrayOf((nal.size ushr 24).toByte(), (nal.size ushr 16).toByte(),
                (nal.size ushr 8).toByte(), nal.size.toByte()))
            out.write(nal)
        }
        return out.toByteArray()
    }

    @Test fun `in-place decrypt matches copying decrypt across a stream of frames`() {
        val rnd = Random(39)
        val frames = List(20) { ByteArray(rnd.nextInt(1, 70_000)).also(rnd::nextBytes) }
        val encrypt = MirrorCrypto.streamCipher(aesKey, ecdh, 42L)
        val encrypted = frames.map { encrypt.update(it) }

        val copying = MirrorCrypto.streamCipher(aesKey, ecdh, 42L)
        val inPlace = MirrorCrypto.streamCipher(aesKey, ecdh, 42L)
        for ((i, frame) in encrypted.withIndex()) {
            val expected = copying.update(frame)
            val buffer = frame.copyOf()
            assertTrue(MirrorCrypto.decryptInPlace(inPlace, buffer))
            assertArrayEquals(expected, buffer)
            assertArrayEquals(frames[i], buffer)
        }
    }

    @Test fun `in-place conversion matches the copying conversion`() {
        val payload = avcc(byteArrayOf(0x67, 1, 2), byteArrayOf(0x68, 3), ByteArray(300) { 0x41 })
        val expected = MirrorCrypto.avccToAnnexB(payload)
        val buffer = payload.copyOf()
        assertTrue(MirrorCrypto.avccToAnnexBInPlace(buffer))
        assertArrayEquals(expected, buffer)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x67, 1, 2), buffer.copyOfRange(0, 7))
    }

    @Test fun `malformed payloads are rejected and left untouched`() {
        val overflow = avcc(byteArrayOf(1, 2, 3)).also { it[3] = 50 }
        val truncated = avcc(byteArrayOf(1, 2, 3)) + byteArrayOf(0, 0)
        val zeroLength = byteArrayOf(0, 0, 0, 0, 9, 9)
        val tooShort = byteArrayOf(0, 0, 1)
        for (bad in listOf(overflow, truncated, zeroLength, tooShort)) {
            val before = bad.copyOf()
            assertEquals(0, MirrorCrypto.avccToAnnexB(bad).size)
            assertFalse(MirrorCrypto.avccToAnnexBInPlace(bad))
            assertArrayEquals(before, bad)
        }
    }
}

package me.rerere.ai.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSendEncodingTest {
    @Test
    fun losslessFallbackAndLegacyWebpBoundary() {
        assertEquals("image/png", ImageEncoding(0, 28).mimeType)
        assertEquals("image/webp", ImageEncoding(1, 28).mimeType)
        assertEquals("image/webp", ImageEncoding(0, 29).mimeType)
        assertEquals(100, ImageEncoding(0, 29).encoderQuality)
        assertEquals(99, ImageEncoding(100, 29).encoderQuality)
        assertEquals(100, ImageEncoding(100, 30).encoderQuality)
        assertEquals("image/webp", ImageEncoding(0, 30).mimeType)
        assertNotEquals(ImageEncoding(0, 30).cacheTag, ImageEncoding(75, 30).cacheTag)
        assertNotEquals(ImageEncoding(0, 28).cacheTag, ImageEncoding(0, 29).cacheTag)
    }

    @Test
    fun preservesAnimatedContainersButConvertsStillImages() {
        fun animated(bytes: ByteArray) = bytes.inputStream().use(::isAnimatedUpload)
        assertTrue(animated("GIF89a".toByteArray()))
        val webp = "RIFF0000WEBPVP8X0000".toByteArray()
        assertTrue(animated(webp + byteArrayOf(2)))
        assertFalse(animated(webp + byteArrayOf(16)))
        assertFalse(animated(webp))
        val png = byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10)
        val header = png + byteArrayOf(0, 0, 0, 13) + "IHDR".toByteArray() + ByteArray(17)
        assertTrue(animated(header + ByteArray(4) + "acTL".toByteArray()))
        assertFalse(animated(header + ByteArray(4) + "IDAT".toByteArray()))
    }
}

package me.rerere.rikkahub.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProviderAvatarCacheTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val cache by lazy { ProviderAvatarCache(temporary.newFolder("provider_avatar_cache")) }

    private fun tempImage(bytes: ByteArray): File {
        val file = temporary.newFile()
        file.writeBytes(bytes)
        return file
    }

    private fun pngBytes() = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3,
    )

    @Test
    fun `same link keeps one local file until discarded`() {
        val url = "https://example.com/logo.png"
        assertNull(cache.uri(url))

        val stored = cache.store(url, "image/png", tempImage(pngBytes()))
        assertNotNull(stored)
        assertEquals(stored, cache.find(url))
        assertEquals("file://${stored!!.absolutePath}", cache.uri(url))
        assertEquals("png", stored.extension)

        // 重复保存同一条链接也只保留一个缓存文件
        val unchanged = cache.store(url, "image/png", tempImage(pngBytes()))
        assertEquals(stored, unchanged)
        assertEquals(stored, cache.find(url))
        assertEquals(1, temporary.root.resolve("provider_avatar_cache").listFiles()!!.size)

        cache.discard(url)
        assertNull(cache.find(url))
        assertFalse(stored.exists())
    }

    @Test
    fun `different links do not share cache entries`() {
        val first = cache.store("https://example.com/a.png", "image/png", tempImage(pngBytes()))!!
        val second = cache.store("https://example.com/b.jpg", "image/jpeg", tempImage(pngBytes()))!!
        assertNotEquals(first, second)
        assertEquals(first, cache.find("https://example.com/a.png"))
        assertEquals(second, cache.find("https://example.com/b.jpg"))

        cache.discard("https://example.com/a.png")
        assertNull(cache.find("https://example.com/a.png"))
        assertTrue(second.exists())
    }

    @Test
    fun `content type or url supplies extension without trusting unsafe names`() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray()
        val fromType = cache.store("https://example.com/image", "image/svg+xml; charset=utf-8", tempImage(svg))!!
        assertEquals("svg", fromType.extension)

        val fromUrl = cache.store("https://example.com/logo.webp", null, tempImage(pngBytes()))!!
        assertEquals("webp", fromUrl.extension)
    }

    @Test
    fun `empty download is rejected and temp file is cleaned`() {
        val empty = temporary.newFile()
        assertNull(cache.store("https://example.com/empty.png", "image/png", empty))
        assertFalse(empty.exists())
    }
}

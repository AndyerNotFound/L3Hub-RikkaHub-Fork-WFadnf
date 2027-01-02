package me.rerere.rikkahub.data.export

import me.rerere.rikkahub.data.model.MemoryFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MemorySerializerTest {
    @Test
    fun `exported memories can be read back`() {
        val files = listOf(
            MemoryFile("/profile.md", "---\nname: profile\n---\n\n- [stated] 住在\"深圳\"\n", updatedAt = 1000),
            MemoryFile("/people/妈妈.md", "", updatedAt = 2000),
        )

        assertEquals(files, MemorySerializer.decode(MemorySerializer.exportToJson(files)))
    }

    @Test
    fun `old LWA archives import with no timestamp`() {
        val old = """{"version":1,"memoryId":"test","files":[{"path":"/me.md","content":"hello"}]}"""
        assertEquals(listOf(MemoryFile("/me.md", "hello", updatedAt = 0)), MemorySerializer.decode(old))
    }

    @Test
    fun `other files are rejected`() {
        listOf(
            "not json",
            "{}",
            """{"version":1,"type":"lorebook","data":{"files":[]}}""",
            """{"version":1,"type":"memory","data":{}}""",
        ).forEach { json ->
            assertThrows(json, IllegalArgumentException::class.java) { MemorySerializer.decode(json) }
        }
    }
}

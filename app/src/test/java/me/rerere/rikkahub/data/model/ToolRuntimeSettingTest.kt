package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRuntimeSettingTest {
    @Test
    fun `the default setting changes nothing and is not persisted`() {
        val default = ToolRuntimeSetting.DEFAULT
        assertTrue(default.isDefault)
        assertNull(default.returnDetails)
        assertEquals(ToolRuntimeSetting.MIN_ROUNDS, default.minRounds)
        assertEquals("{}", encodeToolRuntimeSettings(mapOf("workspace_shell" to default)))
    }

    @Test
    fun `any field deviating from the default makes the entry persist`() {
        val off = ToolRuntimeSetting(returnDetails = false)
        val limited = ToolRuntimeSetting(minRounds = 3)
        listOf(off, limited).forEach { assertFalse(it.isDefault) }

        val stored = mapOf(
            "workspace_shell" to limited,
            "workspace_read_file" to off,
        )
        assertEquals(stored, decodeToolRuntimeSettings(encodeToolRuntimeSettings(stored)))
    }

    @Test
    fun `rounds outside the slider range are pulled back in`() {
        assertEquals(ToolRuntimeSetting.MAX_ROUNDS, ToolRuntimeSetting(minRounds = 99).normalized().minRounds)
        assertEquals(ToolRuntimeSetting.MIN_ROUNDS, ToolRuntimeSetting(minRounds = 0).normalized().minRounds)
        assertEquals(ToolRuntimeSetting.MIN_ROUNDS, ToolRuntimeSetting(minRounds = -5).normalized().minRounds)
    }

    @Test
    fun `legacy and malformed payloads fall back to no overrides`() {
        listOf("", "  ", "null", "[]", "42", "\"x\"", "{\"a\":", "{}").forEach { raw ->
            assertEquals("raw=<$raw>", emptyMap<String, ToolRuntimeSetting>(), decodeToolRuntimeSettings(raw))
        }
    }

    @Test
    fun `a single broken entry does not drop the others`() {
        val decoded = decodeToolRuntimeSettings(
            """
            {
              "workspace_shell": {"minRounds": 4, "returnDetails": false},
              "workspace_grep": 7,
              "workspace_git": {"minRounds": 2, "unknownField": true}
            }
            """.trimIndent(),
        )

        assertEquals(4, decoded.getValue("workspace_shell").minRounds)
        assertEquals(false, decoded.getValue("workspace_shell").returnDetails)
        assertFalse(decoded.containsKey("workspace_grep"))
        assertEquals(2, decoded.getValue("workspace_git").minRounds)
    }

    @Test
    fun `merging shared tools keeps the most conservative return and the strictest rate`() {
        val merged = listOf(
            ToolRuntimeSetting(
                returnDetails = null,
                minRounds = 2,
            ),
            ToolRuntimeSetting(
                returnDetails = false,
                minRounds = 5,
            ),
        ).mergedForSharedTool()

        assertEquals(false, merged.returnDetails)
        assertEquals(5, merged.minRounds)
    }

    @Test
    fun `merging only opted-in returns keeps the provider switch in charge`() {
        // 全部工作区都要求开着回传时才写 true；只要有一个没表态，就交回提供商设置
        assertEquals(
            true,
            listOf(ToolRuntimeSetting(returnDetails = true), ToolRuntimeSetting(returnDetails = true))
                .mergedForSharedTool().returnDetails,
        )
        assertNull(
            listOf(ToolRuntimeSetting(returnDetails = true), ToolRuntimeSetting())
                .mergedForSharedTool().returnDetails,
        )
        assertEquals(ToolRuntimeSetting.DEFAULT, emptyList<ToolRuntimeSetting>().mergedForSharedTool())
    }

    @Test
    fun `an unconfigured tool reads as the default`() {
        val table = mapOf("workspace_shell" to ToolRuntimeSetting(minRounds = 3))
        assertEquals(3, table.runtimeSetting("workspace_shell").minRounds)
        assertEquals(ToolRuntimeSetting.DEFAULT, table.runtimeSetting("workspace_git"))
    }
}

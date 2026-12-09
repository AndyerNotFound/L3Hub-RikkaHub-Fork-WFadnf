package me.rerere.rikkahub.data.model

import me.rerere.ai.core.ResultQueryMode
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
        assertNull(default.resultModes)
        assertEquals("{}", encodeToolRuntimeSettings(mapOf("workspace_shell" to default)))
    }

    @Test
    fun `any field deviating from the default makes the entry persist`() {
        val off = ToolRuntimeSetting(returnDetails = false)
        val limited = ToolRuntimeSetting(minRounds = 3)
        val modes = ToolRuntimeSetting(resultModes = setOf(ResultQueryMode.LINE_RANGE))
        // 全不选也是一次明确的选择，要落盘，不能当成没配过
        val noneSelected = ToolRuntimeSetting(resultModes = emptySet())
        listOf(off, limited, modes, noneSelected).forEach { assertFalse(it.isDefault) }

        val stored = mapOf(
            "workspace_shell" to limited,
            "workspace_grep" to modes,
            "workspace_glob" to noneSelected,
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
              "workspace_git": {"minRounds": 2, "resultModes": ["line_range", "unknown_mode"]}
            }
            """.trimIndent(),
        )

        assertEquals(4, decoded.getValue("workspace_shell").minRounds)
        assertEquals(false, decoded.getValue("workspace_shell").returnDetails)
        assertFalse(decoded.containsKey("workspace_grep"))
        // 认不出的查询方式被忽略，认得的那一条照旧生效
        assertEquals(setOf(ResultQueryMode.LINE_RANGE), decoded.getValue("workspace_git").resultModes)
    }

    @Test
    fun `merging shared tools keeps the most conservative return and the strictest rate`() {
        val merged = listOf(
            ToolRuntimeSetting(
                returnDetails = null,
                minRounds = 2,
                resultModes = setOf(ResultQueryMode.LINE_RANGE),
            ),
            ToolRuntimeSetting(
                returnDetails = false,
                minRounds = 5,
                resultModes = setOf(ResultQueryMode.REGEX_MATCH),
            ),
        ).mergedForSharedTool()

        assertEquals(false, merged.returnDetails)
        assertEquals(5, merged.minRounds)
        assertEquals(
            setOf(ResultQueryMode.LINE_RANGE, ResultQueryMode.REGEX_MATCH),
            merged.resultModes,
        )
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
    fun `merging never invents a mode selection`() {
        // 都没碰过查询方式：合并结果仍是「没碰过」，工具定义保持完整
        assertNull(
            listOf(ToolRuntimeSetting(minRounds = 2), ToolRuntimeSetting(minRounds = 3))
                .mergedForSharedTool().resultModes,
        )
        // 只有一个工作区明确全不选时，结果就是全不选
        assertEquals(
            emptySet<ResultQueryMode>(),
            listOf(ToolRuntimeSetting(resultModes = emptySet()), ToolRuntimeSetting())
                .mergedForSharedTool().resultModes,
        )
    }

    @Test
    fun `an unconfigured tool reads as the default`() {
        val table = mapOf("workspace_shell" to ToolRuntimeSetting(minRounds = 3))
        assertEquals(3, table.runtimeSetting("workspace_shell").minRounds)
        assertEquals(ToolRuntimeSetting.DEFAULT, table.runtimeSetting("workspace_git"))
    }
}

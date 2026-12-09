package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.RESULT_SELECTOR_KEY
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.core.modelParameters
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 运行期设置盖到工具定义之后的行为：回传覆盖与查询方式收窄。
 *
 * 这里直接测投影与 schema，不跑 agent 循环——循环那边的限流另有 ToolThrottleTest。
 */
class ToolRuntimeApplicationTest {
    private fun readTool() = Tool(
        name = "read",
        description = "read",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject { put("path", buildJsonObject { put("type", "string") }) },
                required = listOf("path"),
            )
        },
        execute = { listOf(UIMessagePart.Text("body")) },
        resultType = ToolResultType.READ,
    )

    private fun setting(
        returnDetails: Boolean? = null,
        minRounds: Int = 1,
        modes: Set<ResultQueryMode>? = null,
    ) = ToolRuntimeSetting(returnDetails = returnDetails, minRounds = minRounds, resultModes = modes)

    private fun executedRead(input: String, body: String) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Tool(
                toolCallId = "c1",
                toolName = "read",
                input = input,
                output = listOf(UIMessagePart.Text(body)),
            )
        ),
    )

    @Test
    fun `a global setting turns a read tool into a receipt-only result`() {
        val tool = readTool().withGlobalRuntime(mapOf("read" to setting(returnDetails = false)))
        assertTrue(tool.hasReturnDetailsOverride)

        // 提供商开着详情，但这个工具要求关掉：读取类结果也一起压成回执，只回参数
        val projected = projectToolResultsForModel(
            listOf(executedRead("""{"path":"/a"}""", "secret body")),
            listOf(tool),
            includeDetails = true,
        )

        val output = projected.single().getTools().single().outputText()
        assertFalse(output.contains("secret body"))
        assertTrue(output.contains("/a"))
    }

    @Test
    fun `a failed read still reports why it failed`() {
        val tool = readTool().withGlobalRuntime(mapOf("read" to setting(returnDetails = false)))
        val failed = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Tool(
                    toolCallId = "c1",
                    toolName = "read",
                    input = """{"path":"/missing"}""",
                    output = listOf(UIMessagePart.Text("""{"error":"No such file: /missing"}""")),
                )
            ),
        )

        val output = projectToolResultsForModel(listOf(failed), listOf(tool), includeDetails = true)
            .single().getTools().single().outputText()

        // 关掉回传藏的是正文，失败原因必须留着，否则模型不知道下一步怎么办
        assertTrue(output.contains("No such file"))
    }

    @Test
    fun `a tool without an override still follows the provider switch`() {
        val tool = readTool().withGlobalRuntime(mapOf("other" to setting(returnDetails = false)))
        assertFalse(tool.hasReturnDetailsOverride)
        assertNull(tool.resultSelectorModes)
        assertEquals(1, tool.minRoundsForArguments(buildJsonObject { put("path", "/a") }))

        // 开关打开时读取类结果原样回传
        val output = projectToolResultsForModel(
            listOf(executedRead("""{"path":"/a"}""", "body text")),
            listOf(tool),
            includeDetails = true,
        ).single().getTools().single().outputText()
        assertEquals("body text", output)
    }

    @Test
    fun `a global setting narrows the selector modes`() {
        val tool = readTool().withGlobalRuntime(
            mapOf("read" to setting(modes = setOf(ResultQueryMode.LINE_RANGE)))
        )

        val selector = (tool.modelParameters() as InputSchema.Obj)
            .properties.getValue(RESULT_SELECTOR_KEY).toString()

        assertTrue(selector.contains("line_range"))
        assertFalse(selector.contains("json_pointer"))
        assertFalse(selector.contains("regex"))
    }

    @Test
    fun `an empty mode set drops the selector`() {
        // 全不选是一次明确的选择：这次不注入选择器，结果按默认回传设定走
        val tool = readTool().withGlobalRuntime(
            mapOf("read" to setting(returnDetails = false, modes = emptySet()))
        )

        val schema = tool.modelParameters() as InputSchema.Obj

        assertFalse(schema.properties.containsKey(RESULT_SELECTOR_KEY))
        assertEquals(setOf("path"), schema.properties.keys)
    }

    @Test
    fun `a tool nobody configured keeps the full selector`() {
        val tool = readTool().withGlobalRuntime(emptyMap())

        val schema = tool.modelParameters() as InputSchema.Obj

        assertTrue(schema.properties.containsKey(RESULT_SELECTOR_KEY))
    }

    @Test
    fun `the global rate limit reaches the tool arguments callback`() {
        val tool = readTool().withGlobalRuntime(mapOf("read" to setting(minRounds = 7)))

        assertEquals(7, tool.minRoundsForArguments(buildJsonObject { put("path", "/a") }))
    }

    @Test
    fun `return details override is read per call when it depends on arguments`() {
        // 工作区那套按参数求值：这里手工造一个，确认投影读的是调用结果而不是常量
        val tool = readTool().copy(
            returnDetailsForArguments = { args: JsonElement -> !args.toString().contains("hidden") },
            hasReturnDetailsOverride = true,
        )

        val output = projectToolResultsForModel(
            listOf(executedRead("""{"path":"hidden"}""", "visible body")),
            listOf(tool),
            includeDetails = true,
        ).single().getTools().single().outputText()

        // 参数里带 hidden → 回调返回 false → 只回参数
        assertFalse(output.contains("visible body"))
        assertTrue(output.contains("hidden"))
    }
}

private fun UIMessagePart.Tool.outputText(): String =
    output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }

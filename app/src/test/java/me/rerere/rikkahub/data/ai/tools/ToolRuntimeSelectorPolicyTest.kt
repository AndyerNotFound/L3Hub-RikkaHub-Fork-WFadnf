package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.rikkahub.utils.JsonInstant as json
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ToolRuntimeSelectorPolicyTest {
    private fun tool(setting: ToolRuntimeSetting) = Tool(
        name = "read",
        description = "read",
        resultType = ToolResultType.READ,
        execute = { error("Projection must not execute tools") },
    ).withGlobalRuntime(mapOf("read" to setting))

    private fun message(selector: String) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Tool(
                toolCallId = "call",
                toolName = "read",
                input = """{"path":"/a","result_selector":$selector}""",
                output = listOf(UIMessagePart.Text("private body")),
            ),
        ),
    )

    private fun project(message: UIMessage, tool: Tool): String =
        projectToolResultsForModel(listOf(message), listOf(tool), includeDetails = true)
            .single().getTools().single().output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `stored return-off settings take precedence over a permitted selector`() {
        val tool = tool(ToolRuntimeSetting(returnDetails = false, resultModes = setOf(ResultQueryMode.LINE_RANGE)))
        val original = message("""{"mode":"line_range","start_line":1,"end_line":1}""")
        val projected = project(original, tool)
        assertFalse(projected.contains("private body"))
        assertFalse(projected.contains("result_selection"))
        assertEquals("/a", json.parseToJsonElement(projected).jsonObject["path"]?.jsonPrimitive?.content)
        assertEquals("private body", (original.getTools().single().output.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `stored empty modes reject a stale selector instead of returning its body`() {
        val tool = tool(ToolRuntimeSetting(resultModes = emptySet()))
        val projected = project(message("""{"mode":"line_range","start_line":1,"end_line":1}"""), tool)
        val view = json.parseToJsonElement(projected).jsonObject
        assertEquals("invalid_selector", view["status"]?.jsonPrimitive?.content)
        assertEquals("result_selector_disabled", view["error"]?.jsonPrimitive?.content)
        assertFalse(projected.contains("private body"))
    }

    @Test
    fun `stored field-only modes also reject regex at projection time`() {
        val tool = tool(ToolRuntimeSetting(resultModes = setOf(ResultQueryMode.FIELD_MATCH)))
        val projected = project(message("""{"mode":"line_match","regex":"private.*"}"""), tool)
        val view = json.parseToJsonElement(projected).jsonObject
        assertEquals("result_selector_mode_disabled", view["error"]?.jsonPrimitive?.content)
        assertFalse(view.containsKey("content"))
        assertFalse(projected.contains("private body"))
    }
}

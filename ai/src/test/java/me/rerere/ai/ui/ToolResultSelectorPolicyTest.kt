package me.rerere.ai.ui

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultSelectorPolicyTest {
    private val selectors = listOf(
        """{"mode":"json_pointer","pointer":"/value"}""",
        """{"mode":"line_range","start_line":1,"end_line":1}""",
        """{"mode":"line_match","field":"private"}""",
        """{"mode":"line_match","regex":"private.*"}""",
    )

    private fun definition(
        type: ToolResultType = ToolResultType.READ,
        details: Boolean? = null,
        modes: Set<ResultQueryMode>? = null,
    ) = Tool(
        name = "tool",
        description = "tool",
        resultType = type,
        execute = { error("Projection must never execute the tool") },
        returnDetailsForArguments = { details },
        hasReturnDetailsOverride = details != null,
        resultSelectorModes = modes,
    )

    private fun message(selector: String, output: List<UIMessagePart>) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Tool(
                toolCallId = "call",
                toolName = "tool",
                input = """{"path":"/a","result_selector":$selector}""",
                output = output,
            ),
        ),
    )

    private fun project(message: UIMessage, tool: Tool): UIMessagePart.Tool =
        projectToolResultsForModel(listOf(message), listOf(tool), includeDetails = true)
            .single().getTools().single()

    private fun UIMessagePart.Tool.text() = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `per-tool return off beats every selector for both read and write results`() {
        val output = listOf(UIMessagePart.Text("""{"value":"private body"}"""))
        for (type in ToolResultType.entries) {
            for (selector in selectors) {
                val original = message(selector, output)
                val projected = project(original, definition(type, details = false))
                assertFalse(projected.text().contains("private body"))
                assertFalse(projected.text().contains("result_selection"))
                assertEquals("/a", json.parseToJsonElement(projected.text()).jsonObject["path"]?.jsonPrimitive?.content)
                assertEquals(output, original.getTools().single().output)
                assertEquals(original.getTools().single().input, projected.input)
            }
        }
    }

    @Test
    fun `return off keeps the managed handle instead of selecting its private body`() {
        val output = listOf(
            UIMessagePart.Text("private body and /tmp/private.log").withManagedTaskHandle("task-7", "running"),
        )
        val projected = project(message(selectors[1], output), definition(ToolResultType.WRITE, details = false))
        val receipt = json.parseToJsonElement(projected.text()).jsonObject
        assertEquals("task_handle", receipt["kind"]?.jsonPrimitive?.content)
        assertEquals("task-7", receipt["taskId"]?.jsonPrimitive?.content)
        assertFalse(projected.text().contains("private"))
    }

    @Test
    fun `return off preserves the real failure even when the selector mode is now disabled`() {
        val output = listOf(
            UIMessagePart.Text("""{"error":"permission denied","stdout":"private body"}""")
                .withToolErrorMarker(),
        )
        for (type in ToolResultType.entries) {
            val projected = project(message(selectors[0], output), definition(type, details = false, modes = emptySet()))
            assertTrue(projected.text().startsWith("permission denied"))
            assertTrue(hasToolError(projected.output))
            assertFalse(projected.text().contains("private body"))
            assertFalse(projected.text().contains("result_selector_disabled"))
        }
    }

    @Test
    fun `execution failure without a body marker still wins over selection`() {
        val original = message(selectors[1], listOf(UIMessagePart.Text("actual failure")))
        val failed = original.copy(parts = listOf(original.getTools().single().copy(executionError = true)))
        val projected = project(failed, definition(details = false))
        assertEquals("actual failure", projected.text())
        assertTrue(hasToolError(projected.output))
    }

    @Test
    fun `old successful results obey the current allowed modes without exposing full output`() {
        val cases = listOf(
            emptySet<ResultQueryMode>() to selectors[1],
            setOf(ResultQueryMode.LINE_RANGE) to selectors[0],
            setOf(ResultQueryMode.LINE_RANGE) to selectors[2],
            setOf(ResultQueryMode.FIELD_MATCH) to selectors[3],
            setOf(ResultQueryMode.REGEX_MATCH) to selectors[2],
        )
        val output = listOf(UIMessagePart.Text("""{"value":"private body"}"""))
        for ((modes, selector) in cases) {
            val original = message(selector, output)
            val projected = project(original, definition(modes = modes))
            val view = json.parseToJsonElement(projected.text()).jsonObject
            assertEquals("invalid_selector", view["status"]?.jsonPrimitive?.content)
            assertFalse(view.containsKey("content"))
            assertFalse(projected.text().contains("private body"))
            assertEquals(output, original.getTools().single().output)
        }
    }

    @Test
    fun `argument-dependent return settings are evaluated before selection on every call`() {
        val tool = definition().copy(
            hasReturnDetailsOverride = true,
            returnDetailsForArguments = { args ->
                assertFalse(args.jsonObject.containsKey("result_selector"))
                args.jsonObject["path"]?.jsonPrimitive?.content != "/hidden"
            },
        )
        val visible = message(selectors[1], listOf(UIMessagePart.Text("private body")))
        val hiddenCall = visible.getTools().single().let { it.copy(input = it.input.replace("/a", "/hidden")) }
        val hidden = visible.copy(parts = listOf(hiddenCall))

        assertFalse(project(hidden, tool).text().contains("private body"))
        val selected = json.parseToJsonElement(project(visible, tool).text()).jsonObject
        assertEquals("selected", selected["status"]?.jsonPrimitive?.content)
        assertEquals("1: private body\n", selected["content"]?.jsonPrimitive?.content)
    }

    @Test
    fun `explicit return on still selects a permitted view`() {
        val original = message(selectors[1], listOf(UIMessagePart.Text("wanted\nprivate body")))
        val projected = project(original, definition(details = true, modes = setOf(ResultQueryMode.LINE_RANGE)))
        val view = json.parseToJsonElement(projected.text()).jsonObject
        assertEquals("selected", view["status"]?.jsonPrimitive?.content)
        assertEquals("1: wanted\n", view["content"]?.jsonPrimitive?.content)
        assertFalse(projected.text().contains("private body"))
    }
}

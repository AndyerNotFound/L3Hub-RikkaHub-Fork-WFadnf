package me.rerere.ai.ui

import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultReturnPolicyTest {
    private val output = listOf(UIMessagePart.Text("private result body"))

    private fun message(body: List<UIMessagePart> = output, selector: Boolean = true) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Tool(
                toolCallId = "call",
                toolName = "background",
                input = if (selector) {
                    """{"task_id":"task-1","result_selector":{"mode":"line_range","start_line":1,"end_line":1}}"""
                } else {
                    """{"task_id":"task-1"}"""
                },
                output = body,
            ),
        ),
    )

    private fun tool() = Tool(
        name = "background",
        description = "background",
        resultType = ToolResultType.READ,
        execute = { error("Projection must never execute tools") },
    )

    private fun project(tool: Tool, original: UIMessage = message(), includeDetails: Boolean = true) =
        projectToolResultsForModel(listOf(original), listOf(tool), includeDetails).single().getTools().single()

    private fun UIMessagePart.Tool.text() = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `result-aware return off is detected even without the argument override flag`() {
        val original = message(selector = false)
        var seenKeys: Set<String>? = null
        var seenOutput: List<UIMessagePart>? = null
        val tool = tool().copy(returnDetailsForResult = { args, result ->
            seenKeys = args.jsonObject.keys
            seenOutput = result
            false
        })
        val projected = project(tool, original)
        assertEquals(setOf("task_id"), seenKeys)
        assertEquals(output, seenOutput)
        assertFalse(projected.text().contains("private result body"))
        assertFalse(projected.text().contains("result_selection"))
        assertEquals(output, original.getTools().single().output)
        assertEquals(original.getTools().single().input, projected.input)
    }

    @Test
    fun `result policy never falls back to an argument-based workspace`() {
        var argumentCalls = 0
        var seenKeys: Set<String>? = null
        val tool = tool().copy(
            hasReturnDetailsOverride = true,
            returnDetailsForArguments = { argumentCalls++; true },
            returnDetailsForResult = { args, _ -> seenKeys = args.jsonObject.keys; false },
        )
        assertFalse(project(tool).text().contains("private result body"))
        assertEquals(0, argumentCalls)
        assertEquals(setOf("task_id"), seenKeys)
    }

    @Test
    fun `a null result policy decision follows the request default not the argument callback`() {
        val original = message(selector = false)
        var argumentCalls = 0
        val tool = tool().copy(
            hasReturnDetailsOverride = true,
            returnDetailsForArguments = { argumentCalls++; true },
            returnDetailsForResult = { _, _ -> null },
        )
        assertEquals(output, project(tool, original, includeDetails = true).output)
        assertFalse(project(tool, original, includeDetails = false).text().contains("private result body"))
        assertEquals(0, argumentCalls)
    }

    @Test
    fun `a throwing result resolver hides details instead of exposing the default workspace body`() {
        val tool = tool().copy(
            hasReturnDetailsOverride = true,
            returnDetailsForArguments = { true },
            returnDetailsForResult = { _, _ -> error("Unknown task owner") },
        )
        assertFalse(project(tool).text().contains("private result body"))
    }

    @Test
    fun `failure information survives a failed ownership resolution`() {
        val failure = listOf(
            UIMessagePart.Text("""{"error":"unknown background command","stdout":"private result body"}""")
                .withToolErrorMarker(),
        )
        val tool = tool().copy(returnDetailsForResult = { _, _ -> false })
        val projected = project(tool, message(failure))
        assertEquals("unknown background command", projected.text())
        assertTrue(hasToolError(projected.output))
        assertFalse(projected.text().contains("private result body"))
    }
}

package me.rerere.rikkahub.data.ai

import kotlinx.serialization.json.JsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultSelectorPromptTest {
    @Test
    fun `instruction is omitted when no tool schema exposes result selector`() {
        val tool = tool("read", modes = emptySet())

        assertNull(toolResultSelectorInstruction(listOf(tool)))
        assertNull(toolResultSelectorInstruction(emptyList()))
    }

    @Test
    fun `instruction is included when a tool schema exposes result selector`() {
        val tool = tool("read", modes = setOf(ResultQueryMode.LINE_RANGE))

        val instruction = toolResultSelectorInstruction(listOf(tool))

        assertEquals(TOOL_RESULT_SELECTOR_INSTRUCTION, instruction)
        assertTrue(instruction.orEmpty().contains("to that call"))
    }

    @Test
    fun `multiple selector tools still produce one shared instruction`() {
        val tools = listOf(
            tool("read_a", modes = setOf(ResultQueryMode.LINE_RANGE)),
            tool("read_b", modes = setOf(ResultQueryMode.FIELD_MATCH)),
        )

        assertEquals(TOOL_RESULT_SELECTOR_INSTRUCTION, toolResultSelectorInstruction(tools))
    }

    @Test
    fun `default tool schema enables one shared instruction`() {
        val tool = tool("read", modes = null)

        assertEquals(TOOL_RESULT_SELECTOR_INSTRUCTION, toolResultSelectorInstruction(listOf(tool)))
    }

    private fun tool(name: String, modes: Set<ResultQueryMode>?) = Tool(
        name = name,
        description = "test tool",
        parameters = { InputSchema.Obj(properties = JsonObject(emptyMap())) },
        resultSelectorModes = modes,
        execute = { listOf(UIMessagePart.Text("ok")) },
    )
}

package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.ai.tools.local.TODO_WRITE_PROTOCOL
import me.rerere.rikkahub.data.ai.tools.local.TODO_WRITE_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.todoWriteParameters
import me.rerere.rikkahub.data.model.ToolOverride
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolOverridesTest {
    private val defaultSchema = InputSchema.Obj(
        properties = buildJsonObject { put("path", buildJsonObject { put("type", "string") }) },
        required = listOf("path"),
    )

    private fun tool() = Tool(
        name = "workspace_read_file",
        description = "default description",
        parameters = { defaultSchema },
        systemPrompt = { _, _ -> "default instructions" },
        execute = { emptyList() },
    )

    @Test
    fun `override replaces description instructions and parameters`() {
        val schema = """{"type":"object","properties":{"text":{"type":"string"}}}"""
        val override = ToolOverride(
            name = "workspace_read_file",
            description = "custom description",
            instructions = "custom instructions",
            parameters = schema,
        )

        val result = applyToolOverrides(listOf(tool()), listOf(override)).single()

        assertEquals("custom description", result.description)
        assertEquals("custom instructions", result.systemPrompt(Model(), emptyList()))
        val expected = decodeToolOverrideParameters(schema)
        assertEquals(expected, result.parameters())
    }

    @Test
    fun `missing parts keep the default values`() {
        val result = applyToolOverrides(
            tools = listOf(tool()),
            overrides = listOf(ToolOverride(name = "workspace_read_file", description = "custom")),
        ).single()

        assertEquals("custom", result.description)
        assertEquals("default instructions", result.systemPrompt(Model(), emptyList()))
        assertEquals(defaultSchema, result.parameters())
    }

    @Test
    fun `invalid schema falls back to the default`() {
        val result = applyToolOverrides(
            tools = listOf(tool()),
            overrides = listOf(
                ToolOverride(name = "workspace_read_file", parameters = """{"properties":{}}""")
            ),
        ).single()

        assertEquals(defaultSchema, result.parameters())
    }

    @Test
    fun `overrides for other tools are ignored`() {
        val result = applyToolOverrides(
            tools = listOf(tool()),
            overrides = listOf(ToolOverride(name = "other_tool", description = "custom")),
        ).single()

        assertEquals("default description", result.description)
    }

    @Test
    fun `schema text round trips through the editor format`() {
        val encoded = encodeToolOverrideParameters(defaultSchema)
        val decoded = decodeToolOverrideParameters(encoded)

        assertEquals(defaultSchema, decoded)
    }

    @Test
    fun `blank optional fields remain overridden`() {
        val result = applyToolOverrides(
            tools = listOf(tool()),
            overrides = listOf(
                ToolOverride(
                    name = "workspace_read_file",
                    description = "",
                    instructions = "",
                )
            ),
        ).single()

        assertEquals("", result.description)
        assertEquals("", result.systemPrompt(Model(), emptyList()))
        assertEquals(defaultSchema, result.parameters())
    }

    private fun todoTool() = tool().copy(
        name = TODO_WRITE_TOOL_NAME,
        description = TODO_WRITE_PROTOCOL,
        parameters = ::todoWriteParameters,
    )

    @Test
    fun `todo legacy schema cannot replace the running protocol and stored overrides are unchanged`() {
        val legacy = ToolOverride(
            name = TODO_WRITE_TOOL_NAME,
            description = "Pass the full list every time: it replaces the previous one.",
            instructions = "Always resend the full task list.",
            parameters = """{"type":"object","properties":{"todos":{"type":"array","items":{"type":"object","required":["content"]}}}}""",
        )
        val saved = listOf(legacy)

        val result = applyToolOverrides(listOf(todoTool()), saved).single()

        assertEquals(todoWriteParameters(), result.parameters())
        assertTrue(result.description.startsWith(legacy.description!!))
        assertTrue(result.description.endsWith(TODO_WRITE_PROTOCOL))
        val instructions = result.systemPrompt(Model(), emptyList())
        assertTrue(instructions.startsWith(legacy.instructions!!))
        assertTrue(instructions.endsWith(TODO_WRITE_PROTOCOL))
        assertEquals(listOf(legacy), saved)
        assertEquals(legacy.parameters, saved.single().parameters)
    }

    @Test
    fun `a todo description only override retains the runtime schema and system prompt`() {
        val result = applyToolOverrides(
            listOf(todoTool()),
            listOf(ToolOverride(name = TODO_WRITE_TOOL_NAME, description = "custom wording")),
        ).single()

        assertEquals("custom wording\n\n$TODO_WRITE_PROTOCOL", result.description)
        assertEquals(todoWriteParameters(), result.parameters())
        assertEquals("default instructions", result.systemPrompt(Model(), emptyList()))
    }

    @Test
    fun `even blank todo overrides cannot remove the protocol constraints`() {
        val result = applyToolOverrides(
            listOf(todoTool()),
            listOf(ToolOverride(name = TODO_WRITE_TOOL_NAME, description = "", instructions = "", parameters = "{}")),
        ).single()

        assertTrue(result.description.endsWith(TODO_WRITE_PROTOCOL))
        assertTrue(result.systemPrompt(Model(), emptyList()).endsWith(TODO_WRITE_PROTOCOL))
        assertEquals(todoWriteParameters(), result.parameters())
    }

    @Test
    fun `legacy index-only overrides still end with the stable id requirement`() {
        val legacy = ToolOverride(
            name = TODO_WRITE_TOOL_NAME,
            description = "Update tasks by index only.",
            instructions = "Send {index, status}; ids are not needed.",
            parameters = """{"type":"object","properties":{"todos":{"type":"array"}}}""",
        )
        val result = applyToolOverrides(listOf(todoTool()), listOf(legacy)).single()

        assertTrue(result.description.endsWith(TODO_WRITE_PROTOCOL))
        assertTrue(result.systemPrompt(Model(), emptyList()).endsWith(TODO_WRITE_PROTOCOL))
        assertTrue(TODO_WRITE_PROTOCOL.contains("A stable id is required for every update"))
        assertTrue(TODO_WRITE_PROTOCOL.contains("Index-only legacy updates are rejected"))
        assertEquals(todoWriteParameters(), result.parameters())
    }
}

package me.rerere.ai.ui

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolExecutionStatusTest {
    private val nonScalars = listOf<JsonElement>(
        buildJsonObject { put("nested", true) },
        buildJsonArray { add(JsonPrimitive(1)) },
        JsonNull,
    )

    @Test
    fun `arbitrary status field types never throw during detection or summary`() {
        for (key in listOf("ok", "success", "timedOut", "exitCode")) {
            for (value in nonScalars) {
                val output = listOf(UIMessagePart.Text(buildJsonObject { put(key, value) }.toString()))
                assertFalse("$key=$value", hasToolError(output))
                val forced = projectToolResultForModel(
                    input = "{}", output = output, resultType = ToolResultType.WRITE,
                    includeDetails = false, executionError = true,
                )
                assertTrue(hasToolError(forced))
            }
        }
    }

    @Test
    fun `malformed metadata does not throw and does not hide a real legacy failure`() {
        for (value in nonScalars) {
            val output = listOf(UIMessagePart.Text(
                """{"exitCode":7,"ok":{},"stderr":"access denied"}""",
                metadata = buildJsonObject {
                    put("tool_error", value)
                    put(TOOL_EXECUTION_STATUS_METADATA, value)
                },
            ))
            assertTrue(hasToolError(output))
            assertTrue(toolFailureSummary(output).outputText().contains("code 7"))
        }
        val malformed = UIMessagePart.Text("payload", metadata = buildJsonObject {
            put(TOOL_EXECUTION_STATUS_METADATA, buildJsonObject {
                put("ok", buildJsonArray {})
                put("exitCode", buildJsonObject {})
                put("timedOut", buildJsonArray {})
            })
        })
        assertNull(malformed.toolExecutionStatusOrNull())
        assertFalse(hasToolError(listOf(malformed)))
    }

    @Test
    fun `long failed command uses independent exit code and bounded stderr instead of its body`() {
        val part = UIMessagePart.Text("sensitive stdout\n".repeat(5_000)).withToolExecutionStatus(
            ToolExecutionStatus(exitCode = 23, stderr = "\npermission denied\n" + "sensitive stderr".repeat(4_000))
        )
        val output = listOf(part)
        assertTrue(hasToolError(output))
        val summary = projectToolResultForModel(
            input = """{"command":"write"}""", output = output, resultType = ToolResultType.WRITE,
            includeDetails = false,
        )
        assertTrue(summary.outputText().startsWith("Command exited with code 23"))
        assertTrue(summary.outputText().contains("permission denied"))
        assertFalse(summary.outputText().contains("sensitive stdout"))
        assertFalse(summary.outputText().contains("sensitive stderr"))
        assertEquals(23, summary.single().toolExecutionStatusOrNull()?.exitCode)
        assertTrue(hasToolError(summary))
        assertEquals(summary, projectToolResultForModel("{}", summary, ToolResultType.WRITE, includeDetails = false))
    }

    @Test
    fun `timeout with a zero exit code still fails independently of body length`() {
        val output = listOf(UIMessagePart.Text("x".repeat(40_000)).withToolExecutionStatus(
            ToolExecutionStatus(exitCode = 0, timedOut = true)
        ))
        assertTrue(hasToolError(output))
        assertTrue(toolFailureSummary(output).outputText().startsWith("Command timed out"))
        assertTrue(toolFailureSummary(output).single().toolExecutionStatusOrNull()?.timedOut == true)
    }

    @Test
    fun `a long failed command cannot be filtered as a successful selector result`() {
        val part = UIMessagePart.Text(buildJsonObject {
            put("exitCode", 2)
            put("stdout", "not a successful slice".repeat(3_000))
        }.toString()).withToolExecutionStatus(ToolExecutionStatus(exitCode = 2))
        val tool = Tool(
            name = "workspace_shell", description = "shell", execute = { emptyList() },
            resultType = ToolResultType.WRITE,
            returnDetailsForArguments = { false }, hasReturnDetailsOverride = true,
        )
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(
            UIMessagePart.Tool(
                toolCallId = "call", toolName = tool.name,
                input = """{"command":"write","result_selector":{"mode":"json_pointer","pointer":"/stdout"}}""",
                output = listOf(part),
            )
        ))
        val projected = projectToolResultsForModel(listOf(message), listOf(tool), includeDetails = true)
            .single().getTools().single().output
        assertTrue(projected.outputText().startsWith("Command exited with code 2"))
        assertFalse(projected.outputText().contains("result_selection"))
        assertFalse(projected.outputText().contains("not a successful slice"))
        assertEquals(listOf(part), message.getTools().single().output)
    }

    @Test
    fun `metadata round trip preserves status and existing managed handle`() {
        val part = UIMessagePart.Text("started")
            .withManagedTaskHandle("opaque-task", "running")
            .withToolExecutionStatus(ToolExecutionStatus(exitCode = 0))
        val restored = json.decodeFromString<UIMessagePart.Text>(json.encodeToString(UIMessagePart.Text.serializer(), part))
        assertEquals(part, restored)
        assertEquals(0, restored.toolExecutionStatusOrNull()?.exitCode)
        assertFalse(hasToolError(listOf(restored)))
        val receipt = projectToolResultForModel("{}", listOf(restored), ToolResultType.WRITE, includeDetails = false)
        assertTrue(receipt.outputText().contains("opaque-task"))
        assertTrue(receipt.outputText().contains("task_handle"))
    }

    @Test
    fun `explicit failure on a non text part is still recognized`() {
        val image = UIMessagePart.Image("file:///error.png", metadata = buildJsonObject { put("tool_error", true) })
        assertTrue(hasToolError(listOf(image)))
    }

    @Test
    fun `short shell status is not duplicated and repeated projection is stable`() {
        val output = listOf(UIMessagePart.Text("""{"exitCode":2,"stderr":"denied"}""")
            .withToolExecutionStatus(ToolExecutionStatus(exitCode = 2, stderr = "denied")))
        val once = projectToolResultForModel("{}", output, ToolResultType.WRITE, includeDetails = false)
        val twice = projectToolResultForModel("{}", once, ToolResultType.WRITE, includeDetails = false)
        assertEquals(once, twice)
        assertEquals(1, Regex("exitCode").findAll(once.outputText()).count())
    }

    @Test
    fun `successful data messages never replace a later marked failure reason`() {
        val output = listOf(
            UIMessagePart.Text("""{"message":"all good","data":[1,2]}"""),
            UIMessagePart.Text("MCP call failed: denied").withToolErrorMarker(),
        )
        assertTrue(toolFailureSummary(output).outputText().startsWith("MCP call failed: denied"))
    }

    @Test
    fun `trusted success status is not overridden by payload field names`() {
        val output = listOf(UIMessagePart.Text("""{"error":"a data field"}""")
            .withToolExecutionStatus(ToolExecutionStatus(exitCode = 0)))
        assertFalse(hasToolError(output))
    }

    private fun List<UIMessagePart>.outputText() = filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
}

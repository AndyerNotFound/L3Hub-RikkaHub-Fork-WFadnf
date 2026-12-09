package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.withToolErrorMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostToolOutcomeTest {
    private val args = buildJsonObject {
        put("path", JsonPrimitive("/workspace/a.md"))
        put("text", JsonPrimitive("body that must not travel back"))
    }

    private val writeTool = Tool("workspace_write_file", "", execute = { emptyList() })

    private fun HostToolOutcome.content(args: JsonObject, tool: Tool?, details: Boolean = false): String =
        modelOutput(args, toolName = tool?.name ?: "", tool = tool, includeDetails = details)
            .joinToString("") { (it as UIMessagePart.Text).text }

    @Test
    fun `successful write only sends the call back`() {
        val outcome = HostToolOutcome(
            ToolApprovalState.Approved,
            listOf(UIMessagePart.Text("""{"path":"/workspace/a.md","size":42}""")),
        )

        val content = outcome.content(args, writeTool)

        assertFalse(content.contains("body that must not travel back"))
        assertTrue(content.contains("/workspace/a.md"))
        assertFalse(outcome.failed)
    }

    @Test
    fun `enabled details send the exact result`() {
        val output = listOf(UIMessagePart.Text("""{"path":"/workspace/a.md","size":42}"""))
        val outcome = HostToolOutcome(ToolApprovalState.Approved, output)

        assertEquals(output, outcome.modelOutput(args, writeTool.name, writeTool, includeDetails = true))
    }

    @Test
    fun `denied writes fail and keep the reason`() {
        val outcome = HostToolOutcome(ToolApprovalState.Denied("no"), listOf(UIMessagePart.Text("Tool denied: no")))

        val content = outcome.content(args, writeTool)

        assertTrue(outcome.failed)
        assertTrue(content.contains("no"))
        assertFalse(content.contains("body that must not travel back"))
    }

    @Test
    fun `read tools send their result even when details are off`() {
        val output = listOf(UIMessagePart.Text("file contents"))
        val outcome = HostToolOutcome(ToolApprovalState.Approved, output)
        val readTool = Tool("workspace_read_file", "", resultType = ToolResultType.READ, execute = { emptyList() })

        assertEquals(output, outcome.modelOutput(args, readTool.name, readTool, includeDetails = false))
    }

    @Test
    fun `argument dependent tools are classified per call`() {
        val tool = Tool(
            name = "clipboard_tool",
            description = "",
            resultTypeForArguments = { arguments ->
                val action = (arguments as? JsonObject)?.get("action")?.let { (it as? JsonPrimitive)?.contentOrNull }
                if (action == "read") ToolResultType.READ else ToolResultType.WRITE
            },
            execute = { emptyList() },
        )
        val readArgs = buildJsonObject { put("action", JsonPrimitive("read")) }
        val writeArgs = buildJsonObject {
            put("action", JsonPrimitive("write"))
            put("text", JsonPrimitive("clipboard body"))
        }
        val output = listOf(UIMessagePart.Text("""{"success":true,"text":"clipboard body"}"""))

        assertEquals(output, HostToolOutcome(ToolApprovalState.Approved, output).modelOutput(readArgs, tool.name, tool, false))
        assertFalse(HostToolOutcome(ToolApprovalState.Approved, output).content(writeArgs, tool).contains("clipboard body"))
    }

    @Test
    fun `tool errors are failures even when approved`() {
        val outcome = HostToolOutcome(
            ToolApprovalState.Approved,
            listOf(UIMessagePart.Text("""{"error":"disk full"}""").withToolErrorMarker()),
        )

        assertTrue(outcome.failed)
    }

    @Test
    fun `unresolved tool falls back to the name table`() {
        val outcome = HostToolOutcome(ToolApprovalState.Denied("timed out"), listOf(UIMessagePart.Text("Host tool timed out")))

        val content = outcome.content(args, tool = null)

        assertTrue(outcome.failed)
        assertTrue(content.contains("timed out"))
        assertFalse(content.contains("body that must not travel back"))
    }

    @Test
    fun `a selector returns the untrimmed result for the request side to narrow`() {
        val output = listOf(UIMessagePart.Text("""{"path":"/workspace/a.md","size":42}"""))
        val outcome = HostToolOutcome(ToolApprovalState.Approved, output)
        val selector = buildJsonObject {
            put("mode", JsonPrimitive("json_pointer"))
            put("pointer", JsonPrimitive("/size"))
        }

        // 写入类平时只回执；模型显式要了结果视图，就得把完整结果交回去
        assertEquals(output, outcome.modelOutput(args, writeTool.name, writeTool, false, selector))
        // 没有选择器时仍是写入回执，正文不回传
        val receipt = outcome.modelOutput(args, writeTool.name, writeTool, false).single() as UIMessagePart.Text
        assertFalse(receipt.text.contains("size"))
    }

    @Test
    fun `a selector does not bypass a failure`() {
        val output = listOf(UIMessagePart.Text("""{"error":"disk full"}"""))
        val outcome = HostToolOutcome(ToolApprovalState.Approved, output)
        val selector = buildJsonObject {
            put("mode", JsonPrimitive("line_match"))
            put("field", JsonPrimitive("error"))
        }

        val content = outcome.modelOutput(args, writeTool.name, writeTool, false, selector)
            .joinToString("") { (it as UIMessagePart.Text).text }

        assertEquals("disk full", content)
    }
}

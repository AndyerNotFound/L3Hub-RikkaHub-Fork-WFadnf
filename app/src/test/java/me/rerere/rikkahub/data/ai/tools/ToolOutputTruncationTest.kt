package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.TASK_HANDLE_METADATA
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.projectToolResultForModel
import me.rerere.ai.ui.toolExecutionStatusOrNull
import me.rerere.ai.ui.withManagedTaskHandle
import me.rerere.ai.ui.withToolErrorMarker
import me.rerere.workspace.WorkspaceCommandResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolOutputTruncationTest {
    @Test
    fun `shell exit failure survives the 4K status limit and the 32K body truncation`() {
        val stdout = "sensitive command output\n".repeat(3_000)
        val part = WorkspaceCommandResult(
            exitCode = 9, stdout = stdout, stderr = "write denied\ninternal details",
        ).toToolOutput("non-default workspace")
        assertTrue(part.text.length > 32 * 1024)
        assertTrue(hasToolError(listOf(part)))
        assertEquals(9, part.toolExecutionStatusOrNull()?.exitCode)
        assertTrue(part.text.contains(stdout.replace("\n", "\\n")))

        val truncated = withTruncatedToolText(listOf(part), "[truncated preview]")
        assertTrue(hasToolError(truncated))
        assertEquals(9, truncated.single().toolExecutionStatusOrNull()?.exitCode)
        val summary = projectToolResultForModel("{}", truncated, ToolResultType.WRITE, includeDetails = false)
        assertTrue(summary.text().startsWith("Command exited with code 9"))
        assertTrue(summary.text().contains("write denied"))
        assertFalse(summary.text().contains("sensitive command output"))
    }

    @Test
    fun `shell timeout status survives truncation even with exit zero`() {
        val part = WorkspaceCommandResult(
            exitCode = 0, stdout = "x".repeat(50_000), stderr = "", timedOut = true,
        ).toToolOutput("workspace")
        val truncated = withTruncatedToolText(listOf(part), "preview")
        assertTrue(hasToolError(truncated))
        assertTrue(truncated.single().toolExecutionStatusOrNull()?.timedOut == true)
        assertTrue(projectToolResultForModel("{}", truncated, ToolResultType.WRITE, false).text().contains("timed out"))
    }

    @Test
    fun `successful shell output is not mislabeled by truncation`() {
        val part = WorkspaceCommandResult(exitCode = 0, stdout = "x".repeat(40_000), stderr = "")
            .toToolOutput("workspace")
        val truncated = withTruncatedToolText(listOf(part), "preview")
        assertEquals("preview", truncated.text())
        assertEquals(part.metadata, truncated.single().metadata)
        assertFalse(hasToolError(truncated))
    }

    @Test
    fun `MCP error beyond the preview is retained and summarized instead of becoming a success receipt`() {
        val body = "sensitive MCP body\n".repeat(3_000)
        val error = UIMessagePart.Text("MCP call failed: permission denied").withToolErrorMarker()
        val truncated = withTruncatedToolText(listOf(UIMessagePart.Text(body), error), body.take(30))
        assertTrue(hasToolError(truncated))
        assertEquals(error.metadata, truncated[1].metadata)
        assertEquals("(additional tool output omitted)", (truncated[1] as UIMessagePart.Text).text)
        assertTrue(truncated.text().startsWith("MCP call failed: permission denied"))
        val summary = projectToolResultForModel("{}", truncated, ToolResultType.WRITE, includeDetails = false)
        assertTrue(summary.text().startsWith("MCP call failed: permission denied"))
        assertFalse(summary.text().contains("sensitive MCP body"))
    }

    @Test
    fun `metadata and task handles on multiple text parts are not merged or overwritten`() {
        val first = UIMessagePart.Text("x".repeat(40_000), metadata = buildJsonObject { put("source", "first") })
            .withManagedTaskHandle("task-first", "running")
        val second = UIMessagePart.Text("second", metadata = buildJsonObject { put("source", "second") })
            .withManagedTaskHandle("task-second", "running")
        val image = UIMessagePart.Image("file:///result.png")
        val truncated = withTruncatedToolText(listOf(first, image, second), "preview")
        assertEquals(first.metadata, truncated[0].metadata)
        assertSame(image, truncated[1])
        assertEquals(second.metadata, truncated[2].metadata)
        assertTrue(truncated.filterIsInstance<UIMessagePart.Text>().all { it.text.isNotEmpty() })
        assertEquals(second.metadata?.get(TASK_HANDLE_METADATA), truncated[2].metadata?.get(TASK_HANDLE_METADATA))
        assertFalse(hasToolError(truncated))
        val receipt = projectToolResultForModel("{}", truncated, ToolResultType.WRITE, includeDetails = false)
        assertTrue(receipt.text().contains("task-first"))
    }

    @Test
    fun `a later task handle survives even when the preview text had no metadata`() {
        val task = UIMessagePart.Text("started").withManagedTaskHandle("opaque-task", "running")
        val truncated = withTruncatedToolText(listOf(UIMessagePart.Text("x".repeat(40_000)), task), "preview")
        val receipt = projectToolResultForModel("{}", truncated, ToolResultType.WRITE, includeDetails = false)
        assertTrue(receipt.text().contains("opaque-task"))
        assertTrue(receipt.text().contains("task_handle"))
    }

    private fun List<UIMessagePart>.text() = filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
}

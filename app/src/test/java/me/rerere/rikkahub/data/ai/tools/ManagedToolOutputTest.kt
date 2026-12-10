package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.ToolExecutionStatus
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.ai.ui.withToolExecutionStatus
import me.rerere.rikkahub.data.files.ToolOutputStore
import me.rerere.rikkahub.data.files.toolOutputAttachmentIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.uuid.Uuid

class ManagedToolOutputTest {
    @get:Rule val temporary = TemporaryFolder()
    private val body = "x".repeat(40_000) + "\noriginal tail"
    private val args = JsonObject(emptyMap())
    private fun text(parts: List<UIMessagePart>) = parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `normal and selector execution both retain originals and a restarted tool projects the same view`() = runBlocking {
        val root = temporary.newFolder()
        val owner = Uuid.random()
        var ordinary = 0
        var selected = 0
        val base = Tool(
            name = "read", description = "read", resultType = ToolResultType.READ,
            execute = { ordinary++; listOf(UIMessagePart.Text(body)) },
            executeWithResultSelector = { selected++; listOf(UIMessagePart.Text(body)) },
        )
        val tool = base.withManagedOutput(ToolOutputStore(root), owner)
        val results = listOf(tool.execute(args), checkNotNull(tool.executeWithResultSelector)(args))
        assertEquals(1, ordinary)
        assertEquals(1, selected)
        for (result in results) {
            assertFalse(text(result).contains("original tail"))
            assertEquals(1, result.toolOutputAttachmentIds().size)
            val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Tool(
                "call", "read", """{"result_selector":{"mode":"line_range","start_line":2,"end_line":2}}""", result,
            )))
            val restarted = base.withManagedOutput(ToolOutputStore(root), owner)
            val before = projectToolResultsForModel(listOf(message), listOf(tool), true)
            val after = projectToolResultsForModel(listOf(message), listOf(restarted), true)
            assertEquals(before, after)
            assertTrue(text(after.single().getTools().single().output).contains("original tail"))
            assertEquals(message.getTools().single().input, after.single().getTools().single().input)
        }
    }

    @Test
    fun `failed shell status and output-close policy survive archival and do not run the selector`() = runBlocking {
        val base = Tool(
            name = "shell", description = "shell", resultType = ToolResultType.WRITE,
            execute = { listOf(UIMessagePart.Text(body).withToolExecutionStatus(ToolExecutionStatus(exitCode = 8, stderr = "denied"))) },
            returnDetailsForArguments = { false }, hasReturnDetailsOverride = true,
        )
        val tool = base.withManagedOutput(ToolOutputStore(temporary.newFolder()), Uuid.random())
        val output = tool.execute(args)
        assertTrue(hasToolError(output))
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Tool(
            "call", tool.name, """{"result_selector":{"mode":"line_range","start_line":2,"end_line":2}}""", output,
        )))
        val projected = projectToolResultsForModel(listOf(message), listOf(tool), true).single().getTools().single()
        assertTrue(hasToolError(projected.output))
        assertTrue(text(projected.output).contains("8"))
        assertFalse(text(projected.output).contains("original tail"))
        assertFalse(text(projected.output).contains("result_selection"))
    }

    @Test
    fun `archive failure never discards original and optional shell-copy failure is harmless`() = runBlocking {
        val file = temporary.newFile()
        val base = Tool(name = "read", description = "read", execute = { listOf(UIMessagePart.Text(body)) })
        val failed = base.withManagedOutput(ToolOutputStore(file), Uuid.random())
        assertEquals(body, text(failed.execute(args)))
        val root = temporary.newFolder()
        val retained = base.withManagedOutput(ToolOutputStore(root), Uuid.random()) { _, _ -> error("shell unavailable") }
        val output = retained.execute(args)
        assertEquals(1, output.toolOutputAttachmentIds().size)
        assertFalse(text(output).contains("shell unavailable"))
        assertTrue(root.walkTopDown().any { it.isFile && it.extension == "json" })
    }

    @Test
    fun `cancellation after a side effect still returns its completed receipt for checkpointing`() = runBlocking {
        var returned: List<UIMessagePart>? = null
        var executions = 0
        val base = Tool(name = "write", description = "write", execute = {
            executions++
            currentCoroutineContext().cancel()
            listOf(UIMessagePart.Text(body))
        })
        val tool = base.withManagedOutput(ToolOutputStore(temporary.newFolder()), Uuid.random())
        val job = launch {
            // Mirrors the collector's non-suspending handoff immediately after execute returns.
            returned = tool.execute(args)
        }
        job.join()
        assertEquals(1, executions)
        assertEquals(1, checkNotNull(returned).toolOutputAttachmentIds().size)
    }

    @Test
    fun `calls without a conversation and structured search exemptions retain their full body`() = runBlocking {
        val base = Tool(name = "read", description = "read", execute = { listOf(UIMessagePart.Text(body)) })
        val store = ToolOutputStore(temporary.newFolder())
        assertEquals(body, text(base.withManagedOutput(store, null).execute(args)))
        assertEquals(body, text(base.withManagedOutput(store, Uuid.random(), truncate = false).execute(args)))
    }
}

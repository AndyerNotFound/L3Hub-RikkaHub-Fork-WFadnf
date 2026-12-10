package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolExecutionStatus
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.toolExecutionStatusOrNull
import me.rerere.ai.ui.withToolExecutionStatus
import me.rerere.rikkahub.utils.JsonInstant as json
import me.rerere.rikkahub.service.BackgroundShellTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class BackgroundTaskIdentityTest {
    private val conversationId = Uuid.random()
    private val task = BackgroundShellTask(
        id = "task-1", conversationId = conversationId, workspaceId = "B",
        command = "echo output", logPath = "/tmp/task.log", startedAt = 0,
    )

    private fun marked() = UIMessagePart.Text("private body", metadata = buildJsonObject { put("source", "shell") })
        .withToolExecutionStatus(ToolExecutionStatus(exitCode = 9))
        .withBackgroundTaskIdentity(task)

    @Test
    fun `binding a task identity preserves the body and all other metadata`() {
        val marked = marked()
        assertEquals("private body", marked.text)
        assertEquals(JsonPrimitive("shell"), marked.metadata?.get("source"))
        assertEquals(9, marked.toolExecutionStatusOrNull()?.exitCode)
        assertTrue(hasToolError(listOf(marked)))
        assertEquals("B", listOf(marked).backgroundTaskWorkspaceId(conversationId, task.id))
    }

    @Test
    fun `saved identity survives message serialization and body truncation`() {
        val truncated = withTruncatedToolText(listOf(marked()), "truncated preview")
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = truncated)
        val encoded = json.encodeToString(UIMessage.serializer(), message)
        val restored = json.decodeFromString(UIMessage.serializer(), encoded)
        assertEquals("B", restored.parts.backgroundTaskWorkspaceId(conversationId, task.id))
        assertTrue(hasToolError(restored.parts))
        assertEquals(9, restored.parts.single().toolExecutionStatusOrNull()?.exitCode)
    }

    @Test
    fun `output JSON fields are not trusted as task identity`() {
        val text = UIMessagePart.Text(
            """{"conversation_id":"$conversationId","task_id":"task-1","workspace_id":"B"}""",
        )
        assertNull(listOf(text).backgroundTaskWorkspaceId(conversationId, task.id))
    }

    @Test
    fun `repeated identical metadata is accepted but conflicting identities are not`() {
        val same = listOf(marked(), marked())
        val conflicting = listOf(marked(), marked().withBackgroundTaskIdentity(task.copy(workspaceId = "A")))
        assertEquals("B", same.backgroundTaskWorkspaceId(conversationId, task.id))
        assertNull(conflicting.backgroundTaskWorkspaceId(conversationId, task.id))
    }

    @Test
    fun `mismatched conversation task or blank workspace identities are rejected`() {
        assertNull(listOf(marked()).backgroundTaskWorkspaceId(Uuid.random(), task.id))
        assertNull(listOf(marked()).backgroundTaskWorkspaceId(conversationId, "another-task"))
        val blank = marked().withBackgroundTaskIdentity(task.copy(workspaceId = ""))
        assertNull(listOf(blank).backgroundTaskWorkspaceId(conversationId, task.id))
    }

    @Test
    fun `malformed identity metadata is rejected without throwing`() {
        val key = "background_shell_task_identity"
        for (value in listOf("null", "[]", "false", "{}", """{"workspace_id":[]}""")) {
            val metadata = buildJsonObject { put(key, json.parseToJsonElement(value)) }
            val output = listOf(UIMessagePart.Text("body", metadata = metadata))
            assertNull(output.backgroundTaskWorkspaceId(conversationId, task.id))
        }
        val malformed = buildJsonObject {
            put(key, json.parseToJsonElement("[]"))
        }
        assertNull(listOf(marked(), UIMessagePart.Text("body", metadata = malformed))
            .backgroundTaskWorkspaceId(conversationId, task.id))
    }
}

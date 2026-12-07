package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.withAssistantUpdate
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.uuid.Uuid

class BridgeArchiveStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `archive and all undelivered rounds survive host restart`() = runTest {
        val root = Uuid.random()
        val child = Uuid.random()
        val snapshot = BridgeAgentSnapshot("a1", root.toString(), root.toString(), "target", "task", child.toString(), emptyList(), "Completed", round = 2)
        val archive = BridgeArchive(child, root, snapshot,
            messages = listOf(BridgeMessage("assistant", "done")),
            pendingResults = listOf(BridgeRoundResult("r1", 1, "first"), BridgeRoundResult("r2", 2, "second")))
        BridgeArchiveStore(temp.root).save(archive)
        assertEquals(listOf(archive), BridgeArchiveStore(temp.root).loadAll())
        BridgeArchiveStore(temp.root).delete(child)
        assertTrue(BridgeArchiveStore(temp.root).loadAll().isEmpty())
    }

    @Test
    fun `await output marker acknowledges only its own round`() {
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Tool("call", "await_sub_agent", "{}",
            output = listOf(UIMessagePart.Text("done\n[bridge_result:r1]")))))
        val conversation = Conversation(assistantId = Uuid.random(), messageNodes = emptyList()).updateCurrentMessages(listOf(message))
        assertTrue(conversation.hasBridgeResult("r1"))
        assertFalse(conversation.hasBridgeResult("r2"))
    }

    @Test
    fun `conversation edits cannot erase delegated capability ceiling`() {
        val target = Assistant()
        val delegation = BridgeDelegation(Uuid.random(), "a1", "root", emptySet(), target)
        val conversation = Conversation(assistantId = target.id, messageNodes = emptyList(),
            config = ConversationConfig(bridgeDelegation = delegation))
        val updated = conversation.withAssistantUpdate(target.copy(enableWebSearch = true), Settings(assistants = listOf(target)))
        assertEquals(delegation, updated.config?.bridgeDelegation)
    }
}

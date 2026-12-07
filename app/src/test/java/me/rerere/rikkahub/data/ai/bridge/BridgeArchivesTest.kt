package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.uuid.Uuid

class BridgeArchivesTest {
    @get:Rule val temp = TemporaryFolder()
    private val root = Conversation(assistantId = Uuid.random(), messageNodes = emptyList())
    private val child = Conversation(assistantId = Uuid.random(), parentConversationId = root.id, messageNodes = emptyList())
    private val conversations = mutableMapOf(root.id to root, child.id to child)
    private val notices = mutableListOf<UIMessagePart.Notice>()

    private fun archives(afterUpdate: suspend (Conversation) -> Unit = {}): BridgeArchives = BridgeArchives(
        store = BridgeArchiveStore(temp.root),
        readConversation = { conversations[it] },
        updateConversation = { id, transform ->
            conversations[id]?.let { current ->
                val updated = transform(current)
                conversations[id] = updated
                afterUpdate(updated)
            }
        },
        postNotice = { _, _, notice -> notices += notice },
        noticeTitle = "Result",
    )

    private fun event(status: String = "Completed", round: Long = 1) = BridgeAgentEvent(
        BridgeAgentSnapshot("a1", root.id.toString(), root.id.toString(), "reviewer", "task", child.id.toString(),
            emptyList(), status, round = round, output = if (status == "Completed") "done" else ""),
    )

    @Test
    fun `posting is not acknowledgement and restart retries until parent persistence`() = runTest {
        val first = archives()
        first.save(root.id, child.id, event())
        first.flush(root.id)
        first.flush(root.id)
        assertEquals(1, notices.size)
        assertEquals(1, first.get(child.id)!!.pendingResults.size)
        val recovered = archives()
        recovered.recover()
        assertEquals(2, notices.size)
        conversations[root.id] = root.updateCurrentMessages(listOf(
            UIMessage(role = MessageRole.USER, parts = listOf(notices.last())),
        ))
        recovered.flush(root.id)
        assertTrue(recovered.get(child.id)!!.pendingResults.isEmpty())
        assertEquals(1L, recovered.get(child.id)!!.deliveredRound)
        archives().recover()
        assertEquals(2, notices.size)
    }

    @Test
    fun `an interrupted await releases its claim and only its persisted result acknowledges`() = runTest {
        val archive = archives()
        archive.claim(child.id, root.id)
        archive.save(root.id, child.id, event())
        archive.flush(root.id)
        assertTrue(notices.isEmpty())
        archive.settle(root.id)
        assertEquals(1, notices.size)
        val result = archive.get(child.id)!!.pendingResults.single()
        val fake = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(
            UIMessagePart.Tool("c", "read_file", "{}", listOf(UIMessagePart.Text("[bridge_result:${result.key}]"))),
        ))
        archive.acknowledge(root.updateCurrentMessages(listOf(fake)))
        assertEquals(1, archive.get(child.id)!!.pendingResults.size)
        val awaited = fake.copy(parts = listOf(fake.getTools().single().copy(toolName = "await_sub_agent")))
        archive.acknowledge(root.updateCurrentMessages(listOf(awaited)))
        assertTrue(archive.get(child.id)!!.pendingResults.isEmpty())
    }

    @Test
    fun `recovery fails unfinished work without replaying and stale events cannot reopen it`() = runTest {
        val archive = archives()
        archive.save(root.id, child.id, event("In pending"))
        val recovered = archives()
        recovered.recover()
        assertEquals("Failure", recovered.get(child.id)!!.snapshot.status)
        assertTrue(recovered.get(child.id)!!.snapshot.error!!.contains("not replayed"))
        recovered.save(root.id, child.id, event("In pending"))
        assertEquals("Failure", recovered.get(child.id)!!.snapshot.status)
        recovered.save(root.id, child.id, event("In pending", 2))
        assertEquals(2L, recovered.get(child.id)!!.snapshot.round)
    }

    @Test
    fun `conversation persistence may acknowledge without taking the archive lock recursively`() = runBlocking {
        lateinit var archive: BridgeArchives
        archive = archives { archive.acknowledge(it) }
        // Disk writes use Dispatchers.IO; bound them with wall time, not runTest's virtual clock.
        withTimeout(5_000) { archive.save(root.id, child.id, event()) }
        assertEquals("completed", conversations[child.id]!!.subAgentState)
    }
}

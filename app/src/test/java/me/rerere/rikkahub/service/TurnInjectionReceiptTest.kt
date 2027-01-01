package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import me.rerere.ai.ui.ContextInjection
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.withoutContextInjections
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class TurnInjectionReceiptTest {
    private val user = UIMessage.user("hello")
    private val initial = Conversation.ofId(Uuid.random()).upsertMessage(Uuid.random(), user)
    private val project = ContextInjection(ContextInjection.Kind.AGENT_MD, "app", "~/app/AGENTS.md")
    private val memory = ContextInjection(ContextInjection.Kind.MEMORY)

    @Test
    fun `before first response the receipt survives cancellation and a message JSON round trip`() = runTest {
        val store = FakeConversationStore(initial)
        val session = ConversationSession(initial.id, initial, this, store, {})
        session.initialize(load = { store.persisted })
        val receipt = TurnInjectionReceipt(replyTargetOf(initial, null))
        val waiting = CompletableDeferred<Unit>()
        val job = launch {
            try {
                session.tryUpdate { receipt.prepared(it, listOf(project)) }
                session.flush()
                waiting.complete(Unit)
                awaitCancellation()
            } finally {
                session.finishGeneration()
            }
        }
        waiting.await()
        assertEquals(listOf(project), session.state.value.currentMessages.single().contextInjections)
        assertEquals(listOf(project), checkNotNull(store.persisted).currentMessages.single().contextInjections)
        job.cancelAndJoin()
        val json = JsonInstant.encodeToString(checkNotNull(store.persisted).messageNodes.single().messages)
        val saved = JsonInstant.decodeFromString<List<UIMessage>>(json).single()
        assertEquals(listOf(project), saved.contextInjections)
        assertTrue(saved.getTools().isEmpty())
        assertEquals(user, saved.withoutContextInjections())
    }

    @Test
    fun `first reply takes the receipt and repeated frames and tool steps do not duplicate it`() {
        val target = replyTargetOf(initial, null)
        val receipt = TurnInjectionReceipt(target)
        val waiting = checkNotNull(receipt.prepared(initial, listOf(project)))
        val frame = UIMessage.assistant("first")
        val started = receipt.upsertReply(waiting, target.nodeId, frame)
        assertEquals(user, started.currentMessages.first())
        assertNull(receipt.prepared(started, listOf(project)))
        val next = checkNotNull(receipt.prepared(started, listOf(project, memory)))
        val streamed = receipt.upsertReply(next, target.nodeId, frame.copy(parts = UIMessage.assistant("last").parts))
        assertEquals(listOf(project, memory), streamed.currentMessages.last().contextInjections)
        val compressed = receipt.upsertReply(streamed, Uuid.random(), UIMessage.assistant("continued"))
        assertEquals(1, compressed.currentMessages.count { it.contextInjections.isNotEmpty() })
        assertEquals(listOf(project, memory), compressed.currentMessages.flatMap { it.contextInjections })
    }

    @Test
    fun `regeneration preserves old branch and pending parts before preparation get the new receipt`() {
        val original = UIMessage.assistant("old").copy(contextInjections = listOf(project))
        val nodeId = Uuid.random()
        val previous = initial.upsertMessage(nodeId, original)
        val receipt = TurnInjectionReceipt(replyTargetOf(previous, nodeId))
        val pending = UIMessage.assistant("pending")
        val started = receipt.upsertReply(previous, nodeId, pending)
        val ready = checkNotNull(receipt.prepared(started, listOf(memory)))
        val result = receipt.upsertReply(ready, nodeId, pending)
        assertEquals(original, result.messageNodes.last().messages.first())
        assertEquals(listOf(memory), result.currentMessages.last().contextInjections)
        val resumed = TurnInjectionReceipt(replyTargetOf(result, null))
        assertNull(resumed.prepared(result, listOf(memory)))
    }

    @Test
    fun `retry with nothing injected clears only a stale failed receipt`() {
        val receipt = TurnInjectionReceipt(replyTargetOf(initial, null))
        assertNull(receipt.prepared(initial, emptyList()))
        val failed = checkNotNull(receipt.prepared(initial, listOf(project)))
        val retry = TurnInjectionReceipt(replyTargetOf(failed, null))
        assertEquals(initial, retry.prepared(failed, emptyList()))
    }
}

package me.rerere.rikkahub.data.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class DraftStoreThrottlingTest {
    @get:Rule
    val files = TemporaryFolder()

    private val conversationId = Uuid.random()
    private val nodeId = Uuid.random()
    private val messageId = Uuid.random()

    private fun TestScope.store(wallClock: () -> Long = { testScheduler.currentTime }): DraftStore = DraftStore(
        root = files.root,
        scope = backgroundScope,
        dispatcher = StandardTestDispatcher(testScheduler),
        clock = wallClock,
        monotonicClock = { testScheduler.currentTime },
    )

    private fun message(text: String) = UIMessage(
        id = messageId,
        role = MessageRole.ASSISTANT,
        parts = listOf(UIMessagePart.Text(text)),
    )

    private suspend fun text(store: DraftStore, id: Uuid = conversationId): String? =
        (store.load(id)?.parts?.singleOrNull() as? UIMessagePart.Text)?.text

    @Test
    fun `large drafts cannot bypass the interval on every chunk`() = runTest {
        val store = store()
        val initial = "长".repeat(32_768)
        store.record(conversationId, nodeId, message(initial))
        runCurrent()
        assertEquals(initial, text(store))

        // Each incoming snapshot is already much larger than the former 2048 threshold.
        repeat(79) { index ->
            advanceTimeBy(10)
            store.record(conversationId, nodeId, message(initial + index))
            runCurrent()
            assertEquals(initial, text(store))
        }
        advanceTimeBy(10)
        runCurrent()
        assertEquals(initial + 78, text(store))
    }

    @Test
    fun `a burst saves its final frame without waiting for another chunk`() = runTest {
        val store = store()
        store.record(conversationId, nodeId, message("first"))
        runCurrent()
        advanceTimeBy(100)
        store.record(conversationId, nodeId, message("second"))
        runCurrent()
        advanceTimeBy(100)
        store.record(conversationId, nodeId, message("last"))
        runCurrent()

        advanceTimeBy(599)
        runCurrent()
        assertEquals("first", text(store))
        advanceTimeBy(1)
        runCurrent()
        assertEquals("last", text(store))
    }

    @Test
    fun `concurrent conversations retain their own final frames`() = runTest {
        val store = store()
        val child = Uuid.random()
        store.record(conversationId, nodeId, message("parent"))
        store.record(child, nodeId, message("child"))
        runCurrent()
        assertEquals("parent", text(store))
        assertEquals("child", text(store, child))

        store.record(conversationId, nodeId, message("parent final"))
        store.record(child, nodeId, message("child intermediate"))
        store.record(child, nodeId, message("child final"))
        runCurrent()
        advanceTimeBy(DRAFT_MIN_INTERVAL_MS)
        runCurrent()
        assertEquals("parent final", text(store))
        assertEquals("child final", text(store, child))
    }

    @Test
    fun `clearing one queued conversation does not drop another`() = runTest {
        val store = store()
        val child = Uuid.random()
        store.record(conversationId, nodeId, message("saved"))
        runCurrent()
        store.record(conversationId, nodeId, message("must not return"))
        store.record(child, nodeId, message("keep child"))
        runCurrent()
        store.clear(conversationId)

        advanceTimeBy(DRAFT_MIN_INTERVAL_MS * 2)
        runCurrent()
        assertNull(store.load(conversationId))
        assertEquals("keep child", text(store, child))
    }

    @Test
    fun `a new turn after clear cannot resurrect the previous queued frame`() = runTest {
        val store = store()
        store.record(conversationId, nodeId, message("old saved"))
        runCurrent()
        store.record(conversationId, nodeId, message("old pending"))
        runCurrent()
        store.clear(conversationId)
        store.record(conversationId, Uuid.random(), message("new turn"))

        advanceTimeBy(DRAFT_MIN_INTERVAL_MS * 2)
        runCurrent()
        assertEquals("new turn", text(store))
    }

    @Test
    fun `wall clock changes do not alter the write interval`() = runTest {
        var wallTime = 100_000L
        val store = store { wallTime }
        store.record(conversationId, nodeId, message("first"))
        runCurrent()
        wallTime = 1L
        store.record(conversationId, nodeId, message("after clock correction"))
        runCurrent()
        advanceTimeBy(DRAFT_MIN_INTERVAL_MS)
        runCurrent()

        assertEquals("after clock correction", text(store))
        assertEquals(1L, store.load(conversationId)?.updatedAt)
    }

    @Test
    fun `idle writer does not periodically wake up or rewrite the draft`() = runTest {
        var timingReads = 0
        val store = DraftStore(
            root = files.root,
            scope = backgroundScope,
            dispatcher = StandardTestDispatcher(testScheduler),
            monotonicClock = { timingReads++; testScheduler.currentTime },
        )
        store.record(conversationId, nodeId, message("done"))
        runCurrent()
        val readsAfterWrite = timingReads
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(readsAfterWrite, timingReads)
        assertEquals("done", text(store))
    }
}

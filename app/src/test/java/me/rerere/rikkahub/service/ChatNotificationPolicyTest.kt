package me.rerere.rikkahub.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.uuid.Uuid

class ChatNotificationPolicyTest {
    private val assistant = Assistant(enableNotification = true)
    private val conversation = Conversation(assistantId = assistant.id, messageNodes = emptyList())
    private var now = 0L
    private var reads = 0
    private var settings = Settings(
        assistants = listOf(assistant),
        displaySetting = DisplaySetting(
            enableNotificationOnMessageGeneration = true,
            enableLiveUpdateNotification = true,
        ),
    )

    private fun policy(load: suspend (Uuid) -> Conversation? = { conversation }) = ChatNotificationPolicy(
        settings = { settings },
        loadSummary = { id -> reads++; load(id) },
        clock = { now },
    )

    @Test
    fun `disabled assistant is checked at most once per second`() = runTest {
        settings = settings.copy(assistants = listOf(assistant.copy(enableNotification = false)))
        val policy = policy()
        repeat(100) {
            now = it * 10L
            assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        }
        assertEquals(1, reads)
        now = 1_000
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertEquals(2, reads)
    }

    @Test
    fun `enabled assistant retains the existing notification rate limit`() = runTest {
        val policy = policy()
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        now = 999
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        now = 1_000
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertEquals(2, reads)
    }

    @Test
    fun `foreground and globally disabled notifications never read the database`() = runTest {
        val policy = policy()
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = true))
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = true, statusChange = true))
        assertFalse(policy.allowsCompletion(conversation.id, foreground = true))
        settings = settings.copy(displaySetting = settings.displaySetting.copy(enableNotificationOnMessageGeneration = false))
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false, statusChange = true))
        assertFalse(policy.allowsCompletion(conversation.id, foreground = false))
        assertEquals(0, reads)
    }

    @Test
    fun `disabling live updates still allows completion notifications`() = runTest {
        settings = settings.copy(displaySetting = settings.displaySetting.copy(enableLiveUpdateNotification = false))
        val policy = policy()
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false, statusChange = true))
        assertEquals(0, reads)
        assertTrue(policy.allowsCompletion(conversation.id, foreground = false))
        assertEquals(1, reads)
    }

    @Test
    fun `status transitions and completion are not lost behind a chunk window`() = runTest {
        val policy = policy()
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false, statusChange = true))
        assertTrue(policy.allowsCompletion(conversation.id, foreground = false))
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertEquals(3, reads)
    }

    @Test
    fun `conversations have separate windows and completion clears only its own`() = runTest {
        val policy = policy()
        val child = Uuid.random()
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertTrue(policy.allowsLiveUpdate(child, foreground = false))
        policy.clear(conversation.id)
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertFalse(policy.allowsLiveUpdate(child, foreground = false))
        assertEquals(3, reads)
    }

    @Test
    fun `assistant preference changes are picked up in the next window`() = runTest {
        val policy = policy()
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        settings = settings.copy(assistants = listOf(assistant.copy(enableNotification = false)))
        now = 1_000
        assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false))
        assertFalse(policy.allowsCompletion(conversation.id, foreground = false))
    }

    @Test
    fun `read failures preserve fallback behavior without retrying on every chunk`() = runTest {
        val policy = policy { error("database temporarily unavailable") }
        assertTrue(policy.allowsLiveUpdate(conversation.id, foreground = false))
        repeat(100) { assertFalse(policy.allowsLiveUpdate(conversation.id, foreground = false)) }
        assertEquals(1, reads)
    }

    @Test
    fun `cancelling the metadata read cannot send a notification`() = runTest {
        val policy = policy { throw CancellationException("stop") }
        try {
            policy.allowsLiveUpdate(conversation.id, foreground = false)
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            // Expected: stopping the collector is not a database failure.
        }
    }
}

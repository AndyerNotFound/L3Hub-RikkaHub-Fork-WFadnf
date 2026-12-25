package me.rerere.rikkahub.ui.pages.home

import kotlin.uuid.Uuid
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeAssistantStatusTest {
    @Test
    fun failuresIgnoreGlobalAndStaleTurnErrors() {
        val id = Uuid.random()
        val current = ChatError(error = IllegalStateException(), conversationId = id, timestamp = 100L)
        val errors = listOf(
            current.copy(conversationId = null),
            current.copy(conversationId = Uuid.random()),
            current.copy(timestamp = 99L),
            current,
        )

        assertEquals(setOf(id, requireNotNull(errors[1].conversationId)), currentHomeFailures(errors) { if (it == id) 100L else null })
        assertEquals(setOf(id, errors[1].conversationId), currentHomeFailures(errors) { null })
    }

    @Test
    fun oneAssistantCombinesAttentionFromAllItsConversations() {
        val alpha = Uuid.random()
        val beta = Uuid.random()
        val awaiting = Uuid.random()
        val failed = Uuid.random()
        val running = Uuid.random()
        val edited = Uuid.random()
        val owners = mapOf(awaiting to alpha, failed to alpha, running to beta, edited to beta)
        val status = HomeAssistantStatus(
            awaiting = setOf(awaiting),
            failed = setOf(failed, running),
            running = setOf(running),
            editing = setOf(edited, failed),
        )

        assertEquals(mapOf(alpha to ChatStatus.Awaiting, beta to ChatStatus.Editing), status.byAssistant(owners))
        assertEquals(mapOf(alpha to ChatStatus.Awaiting, beta to ChatStatus.Failed), status.copy(running = emptySet()).byAssistant(owners))
        assertEquals(mapOf(alpha to ChatStatus.Failed, beta to ChatStatus.Editing), status.copy(awaiting = emptySet(), running = emptySet(), failed = setOf(failed)).byAssistant(owners))
        assertEquals(emptyMap<Uuid, ChatStatus>(), status.byAssistant(emptyMap()))
    }

    @Test
    fun assistantStatusPriorityAppliesAcrossConversations() {
        val assistantId = Uuid.random()
        val awaiting = Uuid.random()
        val failed = Uuid.random()
        val editing = Uuid.random()
        val running = Uuid.random()
        val owners = mapOf(awaiting to assistantId, failed to assistantId, editing to assistantId, running to assistantId)
        val status = HomeAssistantStatus(
            awaiting = setOf(awaiting),
            failed = setOf(failed),
            editing = setOf(editing),
            running = setOf(running),
        )

        assertEquals(mapOf(assistantId to ChatStatus.Awaiting), status.byAssistant(owners))
        assertEquals(
            mapOf(assistantId to ChatStatus.Failed),
            status.copy(awaiting = emptySet()).byAssistant(owners),
        )
        assertEquals(
            mapOf(assistantId to ChatStatus.Editing),
            status.copy(awaiting = emptySet(), failed = emptySet()).byAssistant(owners),
        )
        assertEquals(
            mapOf(assistantId to ChatStatus.Running),
            status.copy(awaiting = emptySet(), failed = emptySet(), editing = emptySet()).byAssistant(owners),
        )
    }
}

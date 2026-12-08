package me.rerere.rikkahub.service

import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatErrorVisibilityTest {
    @Test
    fun `conversation cards include global errors and only the active conversation`() {
        val currentId = Uuid.random()
        val otherId = Uuid.random()
        val global = ChatError(error = IllegalStateException("global"))
        val current = ChatError(error = IllegalStateException("current"), conversationId = currentId)
        val other = ChatError(error = IllegalStateException("other"), conversationId = otherId)
        val errors = listOf(global, current, other)

        assertEquals(listOf(global, current), errors.visibleInConversation(currentId))
        assertEquals(listOf(global, other), errors.withoutConversationErrors(currentId))
        assertEquals(listOf(other), errors.withoutVisibleErrors(currentId))
    }
}

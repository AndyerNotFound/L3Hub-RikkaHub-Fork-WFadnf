package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ChatScrollAnchorTest {
    private val user = MessageNode(messages = listOf(UIMessage.user("hi")))
    private val reply = MessageNode(messages = listOf(UIMessage.assistant("hello")))

    @Test
    fun `restoring a short turn reserves space without requesting a scroll`() {
        val state = ChatScrollAnchorState()
        state.onMessagesChanged(listOf(user, reply))
        assertEquals(user.id, state.nodeId)
        assertEquals(0, state.scrollRequest)
        assertFalse(state.pinned)
    }

    @Test
    fun `deleting the latest turn restores the previous anchor`() {
        val state = ChatScrollAnchorState()
        val next = MessageNode(messages = listOf(UIMessage.user("next")))
        state.onMessagesChanged(listOf(user, reply, next))
        state.onMessagesChanged(listOf(user, reply))
        assertEquals(user.id, state.nodeId)
        state.onMessagesChanged(emptyList())
        assertNull(state.nodeId)
    }

    @Test
    fun `follow mode does not reserve space`() {
        val state = ChatScrollAnchorState(followReply = true)
        state.onMessagesChanged(listOf(user, reply))
        assertNull(state.nodeId)
    }
}

package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatScrollAnchorTest {
    private val user = MessageNode(messages = listOf(UIMessage.user("hi")))
    private val reply = MessageNode(messages = listOf(UIMessage.assistant("hello")))

    @Test
    fun `one header hosts both controls and does not count as a message`() {
        assertNull(messageIndexFromChatList(0))
        assertEquals(-1, chatListIndex(-1))
        assertEquals(1, chatListIndex(0))
        listOf(0, 1, 2, 99).forEach { message ->
            assertEquals(message, requireNotNull(messageIndexFromChatList(chatListIndex(message))))
        }
    }

    @Test
    fun `saved reading position is translated only after resolving the node`() {
        val position = ChatPosition.Reading(reply.id, 1, 42)
        assertEquals(2, chatListIndex(position.resolve(listOf(user, reply))))
        assertEquals(1, chatListIndex(position.resolve(listOf(reply))))
        assertEquals(1, chatListIndex(position.resolve(listOf(user))))
    }

    @Test
    fun `send waits for a new user node and requests pin only once`() {
        val state = ChatScrollAnchorState()
        state.anchorNextUserMessage(listOf(user))
        state.onMessagesChanged(listOf(user, reply))
        assertEquals(0, state.scrollRequest)
        val next = MessageNode(messages = listOf(UIMessage.user("next")))
        repeat(2) { state.onMessagesChanged(listOf(user, reply, next)) }
        assertEquals(next.id, state.nodeId)
        assertEquals(1, state.scrollRequest)
        assertFalse(state.allowsImeScroll(-10))
    }

    @Test
    fun `restoring pin does not replay send or override follow mode`() {
        val pin = ChatScrollAnchorState()
        pin.restorePin(user.id)
        assertEquals(user.id, pin.nodeId)
        assertEquals(0, pin.scrollRequest)
        assertFalse(pin.allowsImeScroll(-1))
        val follow = ChatScrollAnchorState(followReply = true)
        follow.restorePin(user.id)
        assertNull(follow.nodeId)
    }

    @Test
    fun `reading position tracks node across insertions and clamps after removal`() {
        val position = ChatPosition.Reading(reply.id, 1, 42)
        val earlier = MessageNode(messages = listOf(UIMessage.user("earlier")))
        assertEquals(2, position.resolve(listOf(earlier, user, reply)))
        assertEquals(0, position.resolve(listOf(user)))
    }

    @Test
    fun `restoring a short turn reserves space without requesting a scroll`() {
        val state = ChatScrollAnchorState()
        state.onMessagesChanged(listOf(user, reply))
        assertEquals(user.id, state.nodeId)
        assertEquals(0, state.scrollRequest)
        assertFalse(state.pinned)
    }

    @Test
    fun `only the same short turn reuses measured space`() {
        val saved = ChatViewport(ChatPosition.Pinned(user.id, 0), user.id, reply.id, 80, 390)
        val state = ChatScrollAnchorState()
        state.restoreMeasurements(saved, listOf(user, reply))
        assertEquals(80, state.anchorMessageHeight)
        assertEquals(390, state.minHeight.intValue)
        assertEquals(0, state.scrollRequest)

        val other = MessageNode(messages = listOf(UIMessage.assistant("new reply")))
        val changed = ChatScrollAnchorState()
        changed.restoreMeasurements(saved, listOf(user, other))
        assertEquals(0, changed.minHeight.intValue)
        val follow = ChatScrollAnchorState(followReply = true)
        follow.restoreMeasurements(saved, listOf(user, reply))
        assertEquals(0, follow.minHeight.intValue)
        state.onMessagesChanged(emptyList())
        assertEquals(0, state.minHeight.intValue)
    }

    @Test
    fun `jumping from the map releases pin and pending send scroll`() {
        val state = ChatScrollAnchorState()
        state.restorePin(user.id)
        state.onReadingJump()
        assertFalse(state.pinned)
        assertTrue(state.restoringReading)
        state.anchorTurnOf(listOf(user, reply), reply.currentMessage.id)
        assertTrue(state.scrollPending)
        state.onReadingJump()
        assertFalse(state.scrollPending)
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

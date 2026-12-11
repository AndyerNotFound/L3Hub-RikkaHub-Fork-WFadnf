package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatReplyLoadingTest {
    private val oldReply = Uuid.random()
    private val newReply = Uuid.random()

    @Test
    fun `waiting for first output does not mark old selected reply as generating`() {
        assertFalse(isGeneratingReply(true, false, null, oldReply, oldReply))
    }

    @Test
    fun `only the new selected branch is generating`() {
        assertTrue(isGeneratingReply(true, false, newReply, newReply, newReply))
        assertFalse(isGeneratingReply(true, false, newReply, oldReply, newReply))
        assertFalse(isGeneratingReply(true, false, newReply, newReply, oldReply))
    }

    @Test
    fun `regenerating an earlier reply does not animate the last reply`() {
        assertTrue(isGeneratingReply(true, false, newReply, newReply, newReply))
        assertFalse(isGeneratingReply(true, false, newReply, oldReply, oldReply))
    }

    @Test
    fun `finished and compressing jobs do not expose streaming windows`() {
        assertFalse(isGeneratingReply(false, false, newReply, newReply, newReply))
        assertFalse(isGeneratingReply(true, true, newReply, newReply, newReply))
    }
}

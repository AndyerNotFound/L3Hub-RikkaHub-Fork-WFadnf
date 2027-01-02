package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBackToBottomTest {
    @Test
    fun `at bottom, following and selecting all hide the button`() {
        assertTrue(shouldShowBackToBottom(true, false, false, false))
        assertFalse(shouldShowBackToBottom(false, false, false, false))
        assertFalse(shouldShowBackToBottom(true, true, false, false))
        assertFalse(shouldShowBackToBottom(true, false, true, false))
        assertFalse(shouldShowBackToBottom(true, false, false, true))
    }

    @Test
    fun `bound visibility tracks list state and clears with the list`() {
        val canScroll = mutableStateOf(true)
        val state = ChatBackToBottomState()
        var jumps = 0
        assertFalse(state.visible)
        state.bind({ canScroll.value }, { jumps++ })
        assertTrue(state.visible)
        canScroll.value = false
        assertFalse(state.visible)
        state.jump?.invoke()
        assertTrue(jumps == 1)
        state.clear()
        assertFalse(state.visible)
        assertNull(state.jump)
    }
}

package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatImeInsetsTest {
    @Test
    fun passiveShowAndHideInterpolateInBothDirections() {
        assertTrue(needsImeTransition(0, 320, 96))
        assertTrue(needsImeTransition(320, 0, 96))
    }

    @Test
    fun normalFramesAndInteractiveReversalFollowTheKeyboard() {
        val heights = listOf(0, 18, 95, 210, 320, 200, 90, 160, 75, 0)
        heights.zipWithNext().forEach { (from, to) ->
            assertFalse(needsImeTransition(from, to, 96))
        }
    }
}

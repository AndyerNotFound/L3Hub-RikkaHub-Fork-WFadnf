package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationDetailsTopSheetTest {
    @Test
    fun shortDragsAndDownwardFlingsKeepDetailsOpen() {
        assertFalse(shouldDismissDetails(-20f, -100f))
        assertFalse(shouldDismissDetails(0f, 900f))
    }

    @Test
    fun longDragOrFastUpwardFlingDismissesDetails() {
        assertTrue(shouldDismissDetails(-64f, 0f))
        assertTrue(shouldDismissDetails(-12f, -700f))
    }
}

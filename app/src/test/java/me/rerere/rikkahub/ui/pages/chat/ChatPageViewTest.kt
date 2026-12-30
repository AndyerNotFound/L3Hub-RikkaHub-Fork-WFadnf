package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPageViewTest {
    @Test
    fun allSecondaryViewsReturnToMessages() {
        assertEquals(false, ChatPageView.Reading.showsPreview)
        assertEquals(ChatPageView.Messages, ChatPageView.Reading.back())
        assertEquals(true, ChatPageView.Map.showsPreview)
        assertEquals(ChatPageView.Messages, ChatPageView.Map.back())
        assertEquals(true, ChatPageView.TaskTree.showsPreview)
        assertEquals(ChatPageView.Messages, ChatPageView.TaskTree.back())
        assertEquals(-ChatPageView.TaskTree.offset, ChatPageView.Map.offset, 0f)
    }
}

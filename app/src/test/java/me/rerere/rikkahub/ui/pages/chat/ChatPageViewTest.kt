package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPageViewTest {
    @Test
    fun readingAndMapReturnToMessages() {
        assertEquals(false, ChatPageView.Reading.showsPreview)
        assertEquals(ChatPageView.Messages, ChatPageView.Reading.back())
        assertEquals(true, ChatPageView.Map.showsPreview)
        assertEquals(ChatPageView.Messages, ChatPageView.Map.back())
    }
}

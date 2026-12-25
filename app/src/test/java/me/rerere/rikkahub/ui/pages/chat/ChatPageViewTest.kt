package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPageViewTest {
    @Test
    fun readingKeepsMessagesAndBackExitsInOneStep() {
        val reading = ChatPageView.Reading
        assertEquals(false, reading.showsPreview)
        assertEquals(ChatPageView.Messages, reading.back())
        assertEquals(true, ChatPageView.Map.showsPreview)
        assertEquals(true, ChatPageView.TaskTree.showsPreview)
    }

    @Test
    fun backReturnsThroughMapBeforeMessages() {
        val map = ChatPageView.TaskTree.back()
        assertEquals(ChatPageView.Map, map)
        assertEquals(ChatPageView.Messages, map.back())
    }

}

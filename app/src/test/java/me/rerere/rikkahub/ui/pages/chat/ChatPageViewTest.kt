package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPageViewTest {
    @Test
    fun readingKeepsMessagesInBothLayoutsAndBackExitsInOneStep() {
        val reading = ChatPageView.Reading
        assertEquals(false, reading.showsPreview)
        assertEquals(reading, reading.forLayout(threePane = true))
        assertEquals(reading, reading.forLayout(threePane = false))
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

    @Test
    fun threePaneKeepsMapUnderTheTaskTreeTab() {
        assertEquals(ChatPageView.Map, ChatPageView.TaskTree.forLayout(threePane = true))
        assertEquals(ChatPageView.Map, ChatPageView.Map.forLayout(threePane = true))
        assertEquals(ChatPageView.Messages, ChatPageView.Messages.forLayout(threePane = true))
    }

    @Test
    fun singlePaneRestoresInlineTree() {
        assertEquals(ChatPageView.TaskTree, ChatPageView.TaskTree.forLayout(threePane = false))
    }
}

package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPageViewTest {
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
    fun singlePaneRestoresFullScreenTree() {
        assertEquals(ChatPageView.TaskTree, ChatPageView.TaskTree.forLayout(threePane = false))
    }
}

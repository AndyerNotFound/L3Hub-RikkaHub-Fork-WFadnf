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

    @Test
    fun treeBoundaryUsesOnlyUnconsumedDistanceAndClampsToPage() {
        assertEquals(0.75f, treeEdgeProgress(1f, 100f, 400f), 0.001f)
        assertEquals(1f, treeEdgeProgress(0.75f, -200f, 400f), 0.001f)
        assertEquals(0f, treeEdgeProgress(0.75f, 500f, 400f), 0.001f)
    }

    @Test
    fun treeReleaseUsesDistanceUnlessFlingOrCancelled() {
        assertEquals(true, settlePreview(true, true, 0f, 400f, 0.8f))
        assertEquals(false, settlePreview(true, true, 0f, 400f, 0.2f))
        assertEquals(false, settlePreview(true, true, -500f, 400f, 0.9f))
        assertEquals(true, settlePreview(true, true, 500f, 400f, 0.1f))
        assertEquals(true, settlePreview(true, false, -500f, 400f, 0.1f))
    }
}

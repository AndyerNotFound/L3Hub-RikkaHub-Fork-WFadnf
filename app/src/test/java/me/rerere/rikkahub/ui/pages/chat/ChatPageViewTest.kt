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

    @Test
    fun slowDragsSettleOnTheNearestPageAndFastFlicksRespectTheExposedSide() {
        for (page in listOf(ChatPageView.Map, ChatPageView.TaskTree)) {
            val side = page.offset
            assertEquals(ChatPageView.Messages, settleChatSwipe(side * 0.4f, 0f, 400f))
            assertEquals(page, settleChatSwipe(side * 0.6f, 0f, 400f))
            assertEquals(page, settleChatSwipe(side * 0.1f, side * 500f, 400f))
            assertEquals(ChatPageView.Messages, settleChatSwipe(side * 0.8f, -side * 500f, 400f))
        }
        assertEquals(ChatPageView.Messages, settleChatSwipe(0f, 2000f, 400f))
    }
}

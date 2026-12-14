package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingSlideTest {
    @Test
    fun barsRetainSystemInsetsAndPanesCollapseCompletely() {
        assertEquals(24, readingExtent(104, 0f, 24))
        assertEquals(64, readingExtent(104, 0.5f, 24))
        assertEquals(104, readingExtent(104, 1f, 24))
        assertEquals(0, readingExtent(310, 0f))
        assertEquals(155, readingExtent(310, 0.5f))
    }

    @Test
    fun overshootCannotProduceNegativeOrOversizedLayout() {
        assertEquals(0, readingExtent(310, -0.03f))
        assertEquals(24, readingExtent(104, -0.03f, 24))
        assertEquals(104, readingExtent(104, 1.03f, 24))
    }
}

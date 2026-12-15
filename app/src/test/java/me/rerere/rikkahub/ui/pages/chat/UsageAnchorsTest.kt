package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageAnchorsTest {
    @Test
    fun followsGenerationRegionUntilBoundaryThenStaysPinned() {
        assertFalse(pinnedAt(499, 500))
        assertTrue(pinnedAt(500, 500))
        assertTrue(pinnedAt(501, 500))
        // 生成区域的槽位滚出组合后仍停在底部，不消失
        assertTrue(pinnedAt(null, 500))
        assertFalse(pinnedAt(499, null))
    }
}

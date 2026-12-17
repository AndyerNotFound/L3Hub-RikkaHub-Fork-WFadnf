package me.rerere.rikkahub.ui.pages.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTabPositionTest {
    @Test
    fun followsDragAcrossPageBoundaryInEitherDirection() {
        assertEquals(0.25f, homeTabPosition(0, 0.25f), 0.0001f)
        assertEquals(0.5f, homeTabPosition(0, 0.5f), 0.0001f)
        assertEquals(0.5f, homeTabPosition(1, -0.5f), 0.0001f)
        assertEquals(0.75f, homeTabPosition(1, -0.25f), 0.0001f)
    }

    @Test
    fun staysInsideTheFourHomePagesAtEdges() {
        assertEquals(0f, homeTabPosition(0, -0.1f), 0f)
        assertEquals(3f, homeTabPosition(3, 0.1f), 0f)
    }
}

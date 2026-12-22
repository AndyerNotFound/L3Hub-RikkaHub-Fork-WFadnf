package me.rerere.rikkahub.ui.pages.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTabPositionTest {
    @Test
    fun mapsStatsChatsAndProfileToTheTwoFabWings() {
        assertEquals(0f, homeFabPosition(0, 0f), 0f)
        assertEquals(0.5f, homeFabPosition(1, 0f), 0f)
        assertEquals(1f, homeFabPosition(2, 0f), 0f)
    }

    @Test
    fun followsDragAcrossPageBoundariesInEitherDirection() {
        assertEquals(0.125f, homeFabPosition(0, 0.25f), 0.0001f)
        assertEquals(0.25f, homeFabPosition(0, 0.5f), 0.0001f)
        assertEquals(0.25f, homeFabPosition(1, -0.5f), 0.0001f)
        assertEquals(0.375f, homeFabPosition(1, -0.25f), 0.0001f)
    }

    @Test
    fun staysInsideTheTwoFabWingsAtEdges() {
        assertEquals(0f, homeFabPosition(0, -0.1f), 0f)
        assertEquals(1f, homeFabPosition(2, 0.1f), 0f)
    }
}

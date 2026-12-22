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
    fun backgroundAndPageMotionStayContinuousWhenTheNearestPageChanges() {
        for (side in listOf(0, 2)) {
            val direction = (side - 1).toFloat()
            for (page in 0..2) {
                val fromCenter = homePageDistance(1, direction * 0.5f, page)
                val fromSide = homePageDistance(side, -direction * 0.5f, page)
                assertEquals(fromCenter, fromSide, 0f)
                assertEquals(if (page == side || page == 1) 0.5f else 1f, fromCenter, 0f)
            }
            assertEquals(0f, homePageDistance(side, 0f, side), 0f)
            assertEquals(1f, homePageDistance(side, 0f, 1), 0f)
            assertEquals(0.25f, homePageDistance(1, 0.25f * direction, 1), 0f)
            assertEquals(0.75f, homePageDistance(side, -0.25f * direction, 1), 0f)
        }
    }

    @Test
    fun staysInsideTheTwoFabWingsAtEdges() {
        assertEquals(0f, homeFabPosition(0, -0.1f), 0f)
        assertEquals(1f, homeFabPosition(2, 0.1f), 0f)
    }
}

package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HomeTabPositionTest {
    @Test
    fun pagesAreOrderedConversationsStatsAndProfile() {
        assertEquals(
            listOf(HomeTab.Conversations, HomeTab.Stats, HomeTab.Profile),
            HomeTab.entries,
        )
    }

    @Test
    fun centerFabAlwaysBindsPrimaryActionInsteadOfSelfTabScroll() {
        assertEquals(HomeCenterAction.NewChat, homeCenterAction(HomeTab.Conversations))
        assertEquals(HomeCenterAction.StatsExport, homeCenterAction(HomeTab.Stats))
        assertEquals(HomeCenterAction.NewChat, homeCenterAction(HomeTab.Profile))
    }

    @Test
    fun currentEntryStaysOnCenterAndTheOtherTwoKeepPageOrderOnTheWings() {
        assertEquals(
            listOf(HomeTab.Stats, HomeTab.Profile),
            homeSideTabs(HomeTab.Conversations),
        )
        assertEquals(
            listOf(HomeTab.Conversations, HomeTab.Profile),
            homeSideTabs(HomeTab.Stats),
        )
        assertEquals(
            listOf(HomeTab.Conversations, HomeTab.Stats),
            homeSideTabs(HomeTab.Profile),
        )
        for (current in HomeTab.entries) {
            val sides = homeSideTabs(current)
            assertEquals(2, sides.size)
            assertFalse(current in sides)
            assertEquals(2, sides.toSet().size)
        }
    }

    @Test
    fun backgroundAndPageMotionStayContinuousAcrossAdjacentPages() {
        for (center in 0..2) {
            for (direction in listOf(-1, 1)) {
                val neighbor = center + direction
                if (neighbor !in 0..2) continue
                for (page in 0..2) {
                    val fromCenter = homePageDistance(center, direction * 0.5f, page)
                    val fromNeighbor = homePageDistance(neighbor, -direction * 0.5f, page)
                    assertEquals(fromCenter, fromNeighbor, 0f)
                }
            }
        }
        assertEquals(0f, homePageDistance(0, 0f, 0), 0f)
        assertEquals(1f, homePageDistance(0, 0f, 2), 0f)
        assertEquals(0.25f, homePageDistance(0, 0.25f, 0), 0f)
        assertEquals(0.75f, homePageDistance(2, -0.25f, 1), 0f)
        assertTrue(homePageDistance(0, 0.25f, 1) > homePageDistance(0, 0.4f, 1))
    }
}

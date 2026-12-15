package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.data.datastore.UsagePlacement
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageAnchorsTest {
    @Test
    fun followsUntilTheBoundaryThenPinsThroughRecycling() {
        assertFalse(docked(UsagePlacement.AUTO, 499, 500))
        assertTrue(docked(UsagePlacement.AUTO, 500, 500))
        assertTrue(docked(UsagePlacement.AUTO, 501, 500))
        assertTrue(docked(UsagePlacement.AUTO, null, 500))
        assertFalse(docked(UsagePlacement.AUTO, 499, null))
    }

    @Test
    fun explicitPlacementDoesNotDependOnScrollOrComposition() {
        for (anchor in listOf(null, -20, 20, 800)) {
            assertFalse(docked(UsagePlacement.FOLLOW, anchor, 500))
            assertTrue(docked(UsagePlacement.FIXED, anchor, 500))
        }
    }
}

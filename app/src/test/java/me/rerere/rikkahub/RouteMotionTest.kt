package me.rerere.rikkahub

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.navigation3.ui.NavDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class RouteMotionTest {
    @Test
    fun chatOverridesAllThreeNavigationPaths() {
        val expected = NavDisplay.transitionSpec { null } +
            NavDisplay.popTransitionSpec { null } +
            NavDisplay.predictivePopTransitionSpec { null }
        assertEquals(expected.keys, chatRouteTransitions.keys)
    }

    @Test
    fun nestedNavigationDoesNotChangeAnEarlierRootFade() {
        val root = routeEnter(isRoot = true)
        val nested = routeEnter(isRoot = false)
        assertNotEquals(root.targetContentEnter, nested.targetContentEnter)
        assertEquals(fadeIn(), root.targetContentEnter)
        assertEquals(fadeOut(), root.initialContentExit)
        assertNotSame(root, routeEnter(isRoot = true))
        assertNotSame(routeReturn(), routeReturn())
    }
}

package me.rerere.rikkahub

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.ui.NavDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteMotionTest {
    private val effects = tween<Float>(durationMillis = 111)
    private val offset = tween<IntOffset>(durationMillis = 222)
    private val spatial = tween<Float>(durationMillis = 333)
    private val specs = RouteMotionSpecs(effects, offset, spatial)
    private val snapSpecs = RouteMotionSpecs(snap(), snap(), snap())

    @Test
    fun chatOverridesAllThreeNavigationPaths() {
        val expected = NavDisplay.transitionSpec { null } +
            NavDisplay.popTransitionSpec { null } +
            NavDisplay.predictivePopTransitionSpec { null }
        assertEquals(expected.keys, chatRouteTransitions(specs).keys)
    }

    @Test
    fun rootFadeUsesProvidedEffectSpec() {
        val root = routeEnter(isRoot = true, specs = specs)
        assertEquals(fadeIn(effects), root.targetContentEnter)
        assertEquals(fadeOut(effects), root.initialContentExit)

        val snapped = routeEnter(isRoot = true, specs = snapSpecs)
        assertEquals(fadeIn(snap()), snapped.targetContentEnter)
        assertNotEquals(root.targetContentEnter, snapped.targetContentEnter)
    }

    @Test
    fun nestedEnterAndReturnKeepTheSlideAndScaleShape() {
        val root = routeEnter(isRoot = true, specs = specs)
        val nested = routeEnter(isRoot = false, specs = specs)
        val back = routeReturn(specs)

        assertNotEquals(root.targetContentEnter, nested.targetContentEnter)
        assertNotEquals(root.initialContentExit, nested.initialContentExit)
        assertTrue(nested.targetContentEnter.toString().contains("Slide - SlideConfig"))
        assertTrue(nested.initialContentExit.toString().contains("Scale - ScaleConfig"))
        assertTrue(back.targetContentEnter.toString().contains("Scale - ScaleConfig"))
        assertFalse(back.initialContentExit.toString().contains("Fade - FadeConfig"))
    }

    @Test
    fun transformsAreFreshInstancesPerTransition() {
        assertNotSame(routeEnter(isRoot = true, specs = specs), routeEnter(isRoot = true, specs = specs))
        assertNotSame(routeReturn(specs), routeReturn(specs))
        assertNotSame(settingsPagePush(true, offset), settingsPagePush(true, offset))
    }

    @Test
    fun settingsSidebarPushTilesVerticallyInBothDirections() {
        val forward = settingsPagePush(forward = true, offset = offset)
        assertTrue(forward.targetContentEnter.toString().contains("Slide"))
        assertTrue(forward.initialContentExit.toString().contains("Slide"))

        val backward = settingsPagePush(forward = false, offset = offset)
        assertTrue(backward.targetContentEnter.toString().contains("Slide"))
        assertTrue(backward.initialContentExit.toString().contains("Slide"))
        assertNotEquals(forward.targetContentEnter, backward.targetContentEnter)
        assertNotEquals(forward.initialContentExit, backward.initialContentExit)
        assertNotEquals(forward, backward)
    }

    @Test
    fun sidebarSceneSwitchOnlyMatchesRootReplacementWithDirectDestinations() {
        assertEquals(
            true,
            settingsSidebarSceneSwitchForward(Screen.SettingPreferences, Screen.SettingProvider, false),
        )
        assertEquals(
            false,
            settingsSidebarSceneSwitchForward(Screen.SettingProvider, Screen.SettingPreferences, false),
        )
        assertNull(settingsSidebarSceneSwitchForward(Screen.SettingPreferences, Screen.SettingProvider, true))
        assertNull(settingsSidebarSceneSwitchForward(Screen.SettingPreferences, Screen.SettingPreferences, false))
        assertNull(settingsSidebarSceneSwitchForward(Screen.Home, Screen.SettingProvider, false))
        assertNull(settingsSidebarSceneSwitchForward("not-screen", Screen.SettingProvider, false))
    }
}

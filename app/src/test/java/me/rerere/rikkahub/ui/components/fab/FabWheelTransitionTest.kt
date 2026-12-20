package me.rerere.rikkahub.ui.components.fab

import android.app.Application
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.rikkahub.ui.components.ai.LocalNewChatReveal
import me.rerere.rikkahub.ui.components.ai.NewChatReveal
import me.rerere.rikkahub.ui.components.ai.rememberNewChatRevealModifier
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class FabWheelTransitionTest {
    @get:Rule val compose = createComposeRule()
    private val route = mutableStateOf("home")
    private val state = AppFabState { route.value }
    private val reveal = NewChatReveal()
    private val button get() = compose.onNodeWithTag(APP_FAB_TAG, useUnmergedTree = true)
    private val actions = mutableListOf<Int>()
    private var taps = 0

    private fun hold() {
        button.performTouchInput {
            down(center)
            moveTo(center, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
        }
        compose.waitForIdle()
    }

    private fun mount() {
        val wheel = List(5) { index ->
            AppFabWheelItem(HugeIcons.BubbleChat, "cell$index", Color.Blue) {
                actions += index
                reveal.start("search", state.takeTransitionSource())
                route.value = "search"
            }
        }
        val sides = listOf(wheel.first(), wheel.last()).map { AppFabSide(it.icon, it.label, it.color, it.onClick) }
        state.present(Any(), AppFabSpec(HugeIcons.MessageAdd01, "home", { taps++ }, sides = sides, wheel = wheel), "home")
        state.present(Any(), AppFabSpec(HugeIcons.BubbleChat, "search", {}), "search")
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNewChatReveal provides reveal, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        reveal.TrackDestination(route.value)
                        if (route.value == "search") {
                            val clock = rememberSlideSpec<Float>(easing = LinearEasing)
                            Box(Modifier.fillMaxSize().then(rememberNewChatRevealModifier("search", clock)))
                        }
                        AppFabHost(state)
                    }
                }
            }
        }
        hold()
        button.performTouchInput { moveTo(center - Offset(0f, 132f)) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun centerOf(label: String) = compose.onNodeWithContentDescription(label, useUnmergedTree = true)
        .fetchSemanticsNode().boundsInRoot.center

    @Test
    fun selectionSurvivesOwnerChangeAndOnlyUnpickedCellsRetract() {
        mount()
        val picked = centerOf("cell2")
        val other = centerOf("cell1")
        val dock = button.fetchSemanticsNode().boundsInRoot.center
        button.performTouchInput { up() }
        val request = compose.runOnIdle { requireNotNull(reveal.current) }
        val exit = requireNotNull(request.departingWheel)
        assertEquals(2, exit.picked)
        assertEquals("search", state.current?.label)
        assertTrue(exit.face.sides.all { it.onClick === NoFabAction })
        assertTrue(exit.face.wheel.all { it.onClick === NoFabAction })
        assertNull(state.takeTransitionSource())
        var retracting = false
        var arriving = false
        repeat(26) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val t = request.progress.value
            if (t in 0.18f..0.38f) {
                assertEquals(picked.x, centerOf("cell2").x, 1f)
                assertEquals(picked.y, centerOf("cell2").y, 1f)
                val distance = (centerOf("cell1") - dock).getDistance()
                assertTrue(distance > 0f && distance < (other - dock).getDistance())
                assertTrue(reveal.fabAlpha > 0f && reveal.fabAlpha < 1f)
                retracting = true
            }
            if (t in 0.70f..0.90f) {
                assertNull(request.departingWheel)
                compose.onNodeWithContentDescription("cell2", useUnmergedTree = true).assertDoesNotExist()
                assertTrue(reveal.fabAlpha > 0f && reveal.fabAlpha < 1f)
                arriving = true
            }
        }
        assertTrue(retracting && arriving)
        assertEquals(listOf(2), actions)
        assertNull(reveal.current)
        assertEquals(1f, reveal.fabAlpha, 0f)
    }

    @Test
    fun cancelThenPopBeforeTheFirstFrameReleasesThePendingSelection() {
        mount()
        button.performTouchInput { moveTo(center); up() }
        compose.mainClock.advanceTimeBy(300)
        compose.runOnIdle {
            assertTrue(actions.isEmpty())
            assertNull(reveal.current)
        }
        compose.mainClock.autoAdvance = true
        hold()
        compose.mainClock.autoAdvance = false
        button.performTouchInput { moveTo(center - Offset(0f, 132f)); up() }
        compose.runOnIdle { assertEquals(0f, requireNotNull(reveal.current).progress.value, 0f) }
        popAndCheckDock()
    }

    @Test
    fun popDuringExpansionRestoresTheOriginalButton() {
        mount()
        button.performTouchInput { up() }
        repeat(7) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.runOnIdle {
            val progress = requireNotNull(reveal.current).progress.value
            assertTrue("Not mid-transition: $progress", progress > 0f && progress < 1f)
        }
        popAndCheckDock()
    }

    private fun popAndCheckDock() {
        compose.runOnIdle {
            assertEquals("search", state.current?.label)
            assertTrue(reveal.reveals("search"))
            route.value = "home"
        }
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.runOnIdle {
            assertNull(reveal.current)
            assertEquals(1f, reveal.fabAlpha, 0f)
            assertEquals("home", state.current?.label)
        }
        compose.onNodeWithContentDescription("cell2", useUnmergedTree = true).assertDoesNotExist()
        button.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, taps) }
    }
}

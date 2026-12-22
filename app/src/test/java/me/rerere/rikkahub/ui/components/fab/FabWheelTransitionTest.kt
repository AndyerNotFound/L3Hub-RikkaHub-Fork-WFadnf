package me.rerere.rikkahub.ui.components.fab

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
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
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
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
    private val state = AppFabState()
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
            }
        }
        val sides = listOf(wheel.first(), wheel.last()).map { AppFabSide(it.icon, it.label, it.color, it.onClick) }
        state.present(Any(), AppFabSpec(HugeIcons.MessageAdd01, "home", { taps++ }, sides = sides, wheel = wheel))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        AppFabHost(state)
                    }
                }
            }
        }
        hold()
        button.performTouchInput { moveTo(center - Offset(0f, 132f)) }
        compose.waitForIdle()
    }

    @Test
    fun selectionDispatchesOnceAndLeavesTheOriginalDockUsable() {
        mount()
        // 普通 Activity 盖住原窗口时，原页面仍然持有自己的 FAB。
        button.performTouchInput { up() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("cell2", useUnmergedTree = true).assertDoesNotExist()
        button.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(2), actions)
            assertEquals(1, taps)
        }
    }

    @Test
    fun cancellingThenPickingDoesNotReplayTheFirstChoice() {
        mount()
        button.performTouchInput { moveTo(center); up() }
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        hold()
        button.performTouchInput { moveTo(center - Offset(0f, 132f)); up() }
        compose.runOnIdle {
            assertEquals(listOf(2), actions)
            assertEquals(0, taps)
        }
    }
}

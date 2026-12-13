package me.rerere.rikkahub.ui.components.ui

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real Compose measurement in a LazyColumn, not a mocked height calculation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScrollFadeWindowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `expanded history can be measured before its content height is known`() {
        host {
            ScrollFadeWindow(open = true, windowed = false, modifier = Modifier.testTag("window")) {
                Box(Modifier.height(180.dp))
            }
        }
        compose.onNodeWithTag("window").assertHeightIsEqualTo(180.dp)
    }

    @Test
    fun `empty expanded history can receive content later`() {
        val height = mutableStateOf(0.dp)
        host {
            ScrollFadeWindow(open = true, windowed = false, modifier = Modifier.testTag("window")) {
                Box(Modifier.height(height.value))
            }
        }
        compose.onNodeWithTag("window").assertHeightIsEqualTo(0.dp)
        compose.runOnIdle { height.value = 160.dp }
        compose.onNodeWithTag("window").assertHeightIsEqualTo(160.dp)
    }

    @Test
    fun `text preview expands to full content after generation then closes and reopens`() {
        previewLifecycle(ScrollFadeWindowHeight)
    }

    @Test
    fun `card preview expands to full content after generation then closes and reopens`() {
        previewLifecycle(ScrollFadeCardWindowHeight)
    }

    @Test
    fun `text window tracks large streaming updates`() {
        val scroll = ScrollState(0)
        val height = mutableStateOf(80.dp)
        host {
            ScrollFadeWindow(true, true, scrollState = scroll) {
                Box(Modifier.height(height.value))
            }
        }
        for (next in listOf(360.dp, 720.dp, 540.dp, 680.dp)) {
            compose.runOnIdle { height.value = next }
            compose.runOnIdle {
                assertTrue(scroll.maxValue in 1 until Int.MAX_VALUE)
                assertEquals(scroll.maxValue, scroll.value)
            }
        }
    }

    @Test
    fun `card window pauses on scroll back and resumes after returning to bottom`() {
        val scroll = ScrollState(0)
        val height = mutableStateOf(180.dp)
        host {
            ScrollFadeWindow(true, true, Modifier.testTag("preview"), ScrollFadeCardWindowHeight, scroll) {
                Box(Modifier.height(height.value))
            }
        }
        val preview = compose.onNodeWithTag("preview")
        preview.performTouchInput { swipeDown() }
        val paused = compose.runOnIdle { scroll.value }
        compose.runOnIdle {
            assertTrue(paused < scroll.maxValue)
            height.value = 210.dp
        }
        compose.runOnIdle { assertEquals(paused, scroll.value) }
        preview.performTouchInput { swipeUp() }
        preview.performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle { height.value = 400.dp }
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value) }
    }

    private fun previewLifecycle(cap: androidx.compose.ui.unit.Dp) {
        val windowed = mutableStateOf(true)
        val open = mutableStateOf(true)
        host {
            ScrollFadeWindow(open.value, windowed.value, Modifier.testTag("window"), height = cap) {
                Box(Modifier.height(320.dp))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(cap)
        compose.runOnIdle { windowed.value = false }
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(320.dp)
        compose.runOnIdle { open.value = false }
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(0.dp)
        compose.runOnIdle { open.value = true }
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(320.dp)
    }

    private fun host(content: @Composable () -> Unit) {
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                LazyColumn(Modifier.size(360.dp, 600.dp)) {
                    item { Column { content() } }
                }
            }
        }
    }
}

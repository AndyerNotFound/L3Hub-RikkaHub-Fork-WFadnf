package me.rerere.rikkahub.ui.components.ui

import android.app.Application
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
import androidx.compose.ui.unit.dp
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
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { windowed.value = false }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(320.dp)
        compose.runOnIdle { open.value = false }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(0.dp)
        compose.runOnIdle { open.value = true }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithTag("window").assertHeightIsEqualTo(320.dp)
    }

    private fun host(content: @Composable () -> Unit) {
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.size(360.dp, 600.dp)) {
                    item { Column { content() } }
                }
            }
        }
    }
}

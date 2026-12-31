package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class ChatViewSwipeTest {
    @get:Rule val compose = createComposeRule()
    private var view by mutableStateOf(ChatPageView.Messages)
    private lateinit var progress: Animatable<Float, *>
    private val page get() = compose.onNodeWithTag("chat")

    private fun host(scrollable: Boolean = false) {
        compose.setContent {
            progress = rememberPreviewSwipeProgress(view)
            Box(
                Modifier.size(360.dp).testTag("chat")
                    .chatViewSwipe(enabled = true, view = view, progress = progress, onViewChange = { view = it }),
            ) {
                if (scrollable) {
                    Box(Modifier.horizontalScroll(rememberScrollState()).size(720.dp, 360.dp))
                }
            }
        }
    }

    @Test
    fun dragCanReverseBeforeReleaseAndCancellationNeverSwitchesPages() {
        host()
        page.performTouchInput {
            down(center)
            moveTo(center - Offset(100f, 0f))
        }
        compose.runOnIdle {
            assertTrue(progress.value in 0.1f..0.3f)
            assertEquals(ChatPageView.Messages, view)
        }
        page.performTouchInput { moveTo(center + Offset(100f, 0f)) }
        compose.runOnIdle { assertTrue(progress.value < 0f) }
        page.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(ChatPageView.Messages, view)
            assertEquals(0f, progress.value, 0f)
        }
    }

    @Test
    fun leftDragPreviewsTheTaskTreeAndCommitsOnlyOnRelease() {
        host()
        page.performTouchInput {
            down(Offset(320f, center.y))
            moveTo(Offset(60f, center.y))
        }
        compose.runOnIdle {
            assertTrue(progress.value > 0.5f)
            assertEquals(ChatPageView.Messages, view)
        }
        page.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(ChatPageView.TaskTree, view)
            assertEquals(1f, progress.value, 0f)
        }
    }

    @Test
    fun rightDragOpensMapAndReverseDragReturnsToMessages() {
        host()
        page.performTouchInput {
            down(Offset(40f, center.y))
            moveTo(Offset(320f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(ChatPageView.Map, view)
            assertEquals(-1f, progress.value, 0f)
        }
        page.performTouchInput {
            down(Offset(320f, center.y))
            moveTo(Offset(40f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(ChatPageView.Messages, view)
            assertEquals(0f, progress.value, 0f)
        }
    }

    @Test
    fun horizontalContentGetsFirstRefusal() {
        host(scrollable = true)
        page.performTouchInput {
            down(Offset(320f, center.y))
            moveTo(Offset(140f, center.y))
            moveTo(Offset(40f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(ChatPageView.Messages, view)
            assertEquals(0f, progress.value, 0f)
        }
    }
}

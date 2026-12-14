package me.rerere.rikkahub.ui.components.ui

import android.app.Application
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SliderState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.ReasoningLevel
import me.rerere.rikkahub.ui.components.ai.LinearReasoningSlider
import me.rerere.rikkahub.ui.floating.dragPanelHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class DragInterruptionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun panelCancellationRollsBackAndNextReleaseCommitsOnce() {
        val events = mutableListOf<String>()
        compose.setContent {
            Box(Modifier.size(200.dp).testTag("panel").pointerInput(Unit) {
                awaitEachGesture {
                    dragPanelHandle(
                        pointer = awaitFirstDown().id,
                        onDelta = { events.add("resize") },
                        onCancel = { events.add("rollback") },
                        onCommit = { events.add("save") },
                    )
                }
            })
        }
        val panel = compose.onNodeWithTag("panel")
        panel.performTouchInput {
            down(center)
            moveTo(Offset(160f, 140f))
            cancel()
        }
        compose.runOnIdle { assertEquals(listOf("resize", "rollback"), events) }
        panel.performTouchInput {
            down(center)
            moveTo(Offset(160f, 140f))
            up()
        }
        compose.runOnIdle { assertEquals(listOf("resize", "rollback", "resize", "save"), events) }
    }

    @Test
    fun cancelledSliderRestoresCommittedLevelWithoutSaving() {
        val last = ReasoningLevel.entries.lastIndex
        val initial = ReasoningLevel.AUTO.ordinal.toFloat()
        val state = SliderState(value = initial, trackRange = 0f..last.toFloat(), steps = last - 1)
        var commits = 0
        compose.setContent {
            LinearReasoningSlider(state, ReasoningLevel.AUTO, true, { commits++ }, Modifier.testTag("slider"))
        }
        val slider = compose.onNodeWithTag("slider")
        slider.performTouchInput {
            down(Offset(30f, 24f))
            moveTo(Offset(300f, 24f))
        }
        compose.runOnIdle { assertTrue(state.value > initial) }
        slider.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(initial, state.value, 0.001f)
            assertEquals(0, commits)
        }
    }

    @Test
    fun removingDividerEndsResizeExactlyOnce() {
        val visible = mutableStateOf(true)
        var starts = 0
        var ends = 0
        compose.setContent {
            if (visible.value) {
                ColumnResizeHandle(
                    onDrag = {},
                    modifier = Modifier.testTag("divider"),
                    onDragStart = { starts++ },
                    onDragEnd = { ends++ },
                )
            }
        }
        compose.onNodeWithTag("divider").performTouchInput {
            down(center)
            moveTo(center + Offset(80f, 0f))
        }
        compose.runOnIdle {
            assertEquals(1, starts)
            assertEquals(0, ends)
            visible.value = false
        }
        compose.runOnIdle { assertEquals(1, ends) }
    }
}

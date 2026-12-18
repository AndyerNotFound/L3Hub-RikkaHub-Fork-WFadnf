package me.rerere.rikkahub.ui.components.fab

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class FabWheelGestureTest {
    @get:Rule val compose = createComposeRule()
    private val events = mutableListOf<String>()
    private val wheel = FabWheelState()
    private val recording = mutableStateOf(false)
    private val button get() = compose.onNodeWithTag("button")

    private fun mount(granted: Boolean = true) {
        val items = List(5) { index ->
            AppFabWheelItem(HugeIcons.BubbleChat, "item$index", Color.Blue) { events += "pick$index" }
        }
        val start: StartFabVoice = {
            events += "start"
            if (granted) {
                recording.value = true
                val stop: () -> Unit = { events += "stop"; recording.value = false }
                stop
            } else null
        }
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val gesture = fabWheelGesture(
                    owner = Unit, items = items, radius = 100.dp, voiceLabel = "voice",
                    tap = { events += "tap" }, startVoice = start, wheel = wheel, recording = recording.value,
                )
                Box(Modifier.size(56.dp).testTag("button").then(gesture))
            }
        }
    }

    private fun hold() {
        button.performTouchInput {
            down(center)
            moveTo(center, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
        }
        compose.runOnIdle { assertTrue(wheel.open) }
    }

    @Test
    fun microphoneDoesNotStealTapTopSlotOrCenterCancel() {
        mount()
        button.performTouchInput { click() }
        hold()
        button.performTouchInput { moveTo(center - Offset(0f, 100f)); up() }
        hold()
        button.performTouchInput { moveTo(center - Offset(0f, 100f)); moveTo(center); up() }
        compose.runOnIdle {
            assertEquals(listOf("tap", "pick2"), events)
            assertFalse(wheel.open)
            assertNull(wheel.selected)
        }
    }

    @Test
    fun movingPastWheelSurvivesRecordingRecompositionUntilUpOrCancel() {
        mount()
        for (cancelled in listOf(false, true)) {
            hold()
            button.performTouchInput { moveTo(center - Offset(0f, 150f)) }
            compose.runOnIdle {
                assertEquals(listOf("start"), events)
                assertFalse(wheel.open)
                assertTrue(wheel.voiceHeld)
            }
            button.performTouchInput {
                moveTo(center - Offset(0f, 100f))
                if (cancelled) cancel() else up()
            }
            compose.runOnIdle {
                assertEquals(listOf("start", "stop"), events)
                assertFalse(wheel.voiceHeld)
                events.clear()
            }
        }
    }

    @Test
    fun permissionPromptDoesNotTriggerStopOrPick() {
        mount(granted = false)
        hold()
        button.performTouchInput {
            moveTo(center - Offset(0f, 150f))
            moveTo(center - Offset(0f, 100f))
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf("start"), events)
            assertFalse(wheel.open)
            assertFalse(wheel.voiceHeld)
        }
    }
}

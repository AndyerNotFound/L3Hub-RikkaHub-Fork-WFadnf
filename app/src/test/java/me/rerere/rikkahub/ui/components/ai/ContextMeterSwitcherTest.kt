package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.ContextMeterStyle
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
import me.rerere.rikkahub.ui.components.message.conversationNerdStats
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w480dp-h960dp-mdpi")
class ContextMeterSwitcherTest {
    @get:Rule val compose = createComposeRule()

    private val bar = ContextMeterStyle.BAR
    private val ring = ContextMeterStyle.RING

    @Test
    fun `short drags return and a reverse fling overrides the displacement`() {
        assertEquals(bar, settleContextMeter(bar, 59f, 899f))
        assertEquals(ring, settleContextMeter(ring, -59f, -899f))
        assertEquals(ring, settleContextMeter(bar, 60f, 0f))
        assertEquals(bar, settleContextMeter(ring, -60f, 0f))
        assertEquals(bar, settleContextMeter(ring, 120f, -900f))
        assertEquals(ring, settleContextMeter(bar, -120f, 900f))
    }

    @Test
    fun `gauge uses live samples during generation and a bounded average after it stops`() {
        val sample = GenerationSpeed(live = 12f, peak = 48f)
        assertEquals(0.25f, sample.ratio(true, 36f), 0.001f)
        assertEquals(0.75f, sample.ratio(false, 36f), 0.001f)
        assertEquals(1f, sample.ratio(false, 60f), 0.001f)
        assertEquals(0f, GenerationSpeed().ratio(false, null), 0f)
    }

    @Test
    fun `swipe shares request and session readings without moving the dock or activating buttons`() {
        val settings = Settings()
        val style = mutableStateOf(bar)
        val mounted = mutableStateOf(true)
        val narrow = mutableStateOf(false)
        val saved = mutableListOf<ContextMeterStyle>()
        var taps = 0
        var holds = 0
        val message = UIMessage(
            role = MessageRole.ASSISTANT, parts = emptyList(), generationTimeMs = 2000L,
            usage = TokenUsage(promptTokens = 250, cachedTokens = 100, completionTokens = 128),
        )
        val data = FabUsage(
            input = 250, limit = 1000, cachedInput = 100, output = 128, outputLimit = 256,
            stats = listOf(message, message.copy()).conversationNerdStats(),
            running = false, detailed = true, showSpeed = true,
            onShowUsage = { taps++ }, onShowStats = { holds++ },
            onMeterStyleChange = { saved.add(it); style.value = it },
        )
        compose.setContent {
            MaterialTheme {
                val display = settings.displaySetting.copy(
                    contextMeterStyle = style.value, usageNumberFormat = UsageNumberFormat.FULL,
                )
                CompositionLocalProvider(
                    LocalSettings provides settings.copy(displaySetting = display),
                    LocalAnimationsEnabled provides false,
                    LocalDensity provides Density(1f, if (narrow.value) 1.4f else 1f),
                ) {
                    if (mounted.value) Box(Modifier.width(if (narrow.value) 220.dp else 440.dp)) {
                        ContextUsageMeter(data, interactive = true)
                    }
                }
            }
        }
        val meter = compose.onNode(hasClickAction())
        fun checkReadings() {
            meter.assertTextContains("64.0 tok/s")
            meter.assertTextContains("Input 500 · Cached 200")
            meter.assertTextContains("Output 256 · Total 756")
        }
        checkReadings()
        meter.assertTextContains("250 / 1000 · 25%")
        val wideBounds = meter.fetchSemanticsNode().boundsInRoot
        meter.performTouchInput {
            down(center)
            moveBy(Offset(110f, 0f))
            cancel()
        }
        compose.runOnIdle { assertEquals(emptyList<ContextMeterStyle>(), saved) }
        meter.performTouchInput { swipeRight() }
        checkReadings()
        meter.assertTextContains("25%").assertTextContains("250 / 1000")
        meter.assertTextContains("50%").assertTextContains("128 / 256")
        assertEquals(wideBounds, meter.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertEquals(listOf(ring), saved)
            assertEquals(0, taps + holds)
            mounted.value = false
        }
        meter.assertDoesNotExist()
        compose.runOnIdle { narrow.value = true; mounted.value = true }
        meter.assertTextContains("25%")
        val narrowBounds = meter.fetchSemanticsNode().boundsInRoot
        meter.performTouchInput { click() }
        meter.performTouchInput { longClick() }
        meter.performTouchInput { swipeLeft() }
        checkReadings()
        meter.assertTextContains("128 / 256 · 50%")
        assertEquals(narrowBounds, meter.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertEquals(listOf(ring, bar), saved)
            assertEquals(1, taps)
            assertEquals(1, holds)
        }
    }
}

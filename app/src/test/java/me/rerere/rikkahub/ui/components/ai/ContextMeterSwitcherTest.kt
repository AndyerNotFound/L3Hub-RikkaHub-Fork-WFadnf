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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.ContextMeterStyle
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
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
    fun `tap and swipe swap bars and rings without losing readings or bounds`() {
        val settings = Settings()
        val style = mutableStateOf(bar)
        val narrow = mutableStateOf(false)
        val saved = mutableListOf<ContextMeterStyle>()
        val data = FabUsage(
            input = 250, limit = 1000, cachedInput = 100, output = 128, outputLimit = 256,
            running = false,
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
                    Box(Modifier.width(if (narrow.value) 220.dp else 440.dp)) {
                        ContextUsageMeter(data) { next ->
                            saved.add(next)
                            style.value = next
                        }
                    }
                }
            }
        }
        val meter = compose.onNode(hasClickAction())
        // 条形层把读数和百分比连成一行；环形层拆成独立文本，断言口径不同。
        fun checkBarReadings() {
            meter.assertTextContains("250 / 1000 · 25%")
            meter.assertTextContains("128 / 256 · 50%")
        }
        fun checkRingReadings() {
            meter.assertTextContains("250 / 1000")
            meter.assertTextContains("25%")
            meter.assertTextContains("128 / 256")
            meter.assertTextContains("50%")
        }
        checkBarReadings()
        val wideBounds = meter.fetchSemanticsNode().boundsInRoot
        // 未松手的拖动回到原位，不写设置。
        meter.performTouchInput {
            down(center)
            moveBy(Offset(110f, 0f))
            cancel()
        }
        compose.runOnIdle { assertEquals(emptyList<ContextMeterStyle>(), saved) }
        meter.performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(listOf(ring), saved) }
        checkRingReadings()
        // 两层同宽共用最大高度，切换图形不改变看板占位。
        assertEquals(wideBounds, meter.fetchSemanticsNode().boundsInRoot)
        meter.performClick()
        compose.runOnIdle { assertEquals(listOf(ring, bar), saved) }
        checkBarReadings()
        // 大字体窄窗下条形层转为上下排列，读数不变。
        compose.runOnIdle { narrow.value = true }
        checkBarReadings()
    }
}
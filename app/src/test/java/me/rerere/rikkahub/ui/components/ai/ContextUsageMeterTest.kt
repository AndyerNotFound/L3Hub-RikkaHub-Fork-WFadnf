package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.ui.components.message.conversationNerdStats
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ContextUsageMeterTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `meter fades on first mount exit reversal and return after a frozen frame`() {
        val visible = mutableStateOf(true)
        val generation = mutableIntStateOf(0)
        lateinit var opacity: State<Float>
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalAnimationsEnabled provides true) {
                opacity = rememberUsageAlpha(visible.value, generation.intValue)
            }
        }
        fun sample(count: Int) = List(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { opacity.value }
        }
        fun assertFadeIn(frames: List<Float>) {
            assertTrue("Missing intermediate frames: $frames", frames.count { it > 0f && it < 1f } >= 4)
            assertTrue("Discontinuous fade: $frames", frames.zipWithNext().all { (a, b) -> b - a in 0f..0.2f })
            assertEquals(1f, frames.last(), 0f)
        }
        assertFadeIn(sample(16))
        compose.runOnIdle { visible.value = false }
        val halfway = sample(6).last()
        assertTrue(halfway > 0f && halfway < 1f)
        compose.runOnIdle { visible.value = true }
        val reversed = sample(16)
        assertTrue(kotlin.math.abs(reversed.first() - halfway) < 0.2f)
        assertEquals(1f, reversed.last(), 0f)
        compose.runOnIdle { visible.value = false }
        val frozen = sample(6).last()
        assertTrue("Expected an interrupted exit, got $frozen", frozen > 0.2f && frozen < 1f)
        val oldOpacity = compose.runOnIdle { opacity }
        compose.runOnIdle {
            generation.intValue++
            visible.value = true
        }
        // Ignore a frame still reading the previous generation. The fresh fade can
        // already be one tick in by the time the test reads its opacity.
        compose.mainClock.advanceTimeUntil(timeoutMillis = 200) { opacity !== oldOpacity }
        val resumed = listOf(compose.runOnIdle { opacity.value }) + sample(16)
        assertTrue("Resume should restart near zero, not $frozen: $resumed", resumed.first() in 0f..0.2f)
        assertFadeIn(resumed)
        compose.runOnIdle { visible.value = false }
        val exiting = sample(16)
        assertEquals(0f, exiting.last(), 0f)
        assertFadeIn(exiting.asReversed())
    }

    @Test
    fun `disabled animations use the target opacity immediately`() {
        val visible = mutableStateOf(true)
        lateinit var opacity: State<Float>
        compose.setContent {
            CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                opacity = rememberUsageAlpha(visible.value, 0)
            }
        }
        compose.runOnIdle { assertEquals(1f, opacity.value, 0f) }
        compose.runOnIdle { visible.value = false }
        compose.runOnIdle { assertEquals(0f, opacity.value, 0f) }
    }

    private val usage = TokenUsage(promptTokens = 250, completionTokens = 128)
    private val detailedMessage = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = emptyList(),
        usage = usage,
        generationTimeMs = 2_000,
        firstTokenTimeMs = 840,
        stepCount = 2,
        costTracked = true,
    )

    @Test
    fun `history totals do not inflate either request water level`() {
        val stats = requireNotNull(listOf(detailedMessage, detailedMessage.copy()).conversationNerdStats())
        val data = FabUsage(250, 1000, stats, false, true, true, {}, output = 128, outputLimit = 256)
        assertEquals(0.25f, requireNotNull(data.fraction), 0.001f)
        assertEquals(0.5f, requireNotNull(data.outputFraction), 0.001f)
        assertEquals(500, stats.total.promptTokens)
        assertEquals(256, stats.total.completionTokens)
        assertEquals(420L, stats.avgTtftMillis)
    }

    @Test
    fun `missing and zero duration increase usage without inflating speed`() {
        val messages = mutableListOf(detailedMessage)
        repeat(20) { index ->
            messages += detailedMessage.copy(generationTimeMs = if (index % 2 == 0) null else 0L)
            val stats = requireNotNull(messages.conversationNerdStats())
            assertEquals(128 * messages.size, stats.total.completionTokens)
            assertEquals(64f, requireNotNull(stats.tps), 0.001f)
            assertEquals(15.625f, requireNotNull(stats.interTokenMillis), 0.001f)
        }
    }

    @Test
    fun `no valid timing means no speed`() {
        val stats = requireNotNull(listOf(
            detailedMessage.copy(generationTimeMs = null),
            detailedMessage.copy(generationTimeMs = 0L),
            detailedMessage.copy(usage = usage.copy(completionTokens = 0)),
        ).conversationNerdStats())
        assertEquals(256, stats.total.completionTokens)
        assertNull(stats.tps)
        assertNull(stats.interTokenMillis)
    }

    @Test
    fun `mixed history preserves per step samples and timed legacy messages`() {
        val rated = detailedMessage.copy(stepRateCount = 2, stepTpsSum = 40.0, stepTpotSum = 150.0)
        val legacy = detailedMessage.copy(stepCount = 1, usage = usage.copy(completionTokens = 20))
        val noTime = detailedMessage.copy(generationTimeMs = null)
        val stats = requireNotNull(listOf(rated, legacy, noTime).conversationNerdStats())
        assertEquals(276, stats.total.completionTokens)
        assertEquals(50f / 3, requireNotNull(stats.tps), 0.001f)
        assertEquals(250f / 3, requireNotNull(stats.interTokenMillis), 0.001f)
    }

    @Test
    fun `missing limits are independent and output is clamped to the reference maximum`() {
        val data = FabUsage(null, 0, null, false, false, false, {}, output = 150, outputLimit = 100)
        assertNull(data.fraction)
        assertEquals(1f, requireNotNull(data.outputFraction), 0f)
        assertEquals(0f, requireNotNull(data.copy(output = -1).outputFraction), 0f)
        assertNull(data.copy(outputLimit = 0).outputFraction)
        assertNull(data.copy(output = null).outputFraction)
    }

    @Test
    fun `missing input after compression does not invent a percentage`() {
        val data = FabUsage(null, 1000, null, false, false, false, {})
        assertEquals(null, data.fraction)
    }
}

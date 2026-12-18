package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import me.rerere.rikkahub.ui.components.message.conversationNerdStats
import androidx.compose.ui.test.junit4.createComposeRule
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `meter fades continuously and is gone before the editor covers it`() {
        val samples = (0..40).map { usageAlpha(it / 100f) }
        assertEquals(1f, samples.first(), 0f)
        assertEquals(0f, samples.last(), 0f)
        samples.zipWithNext().forEach { (previous, next) ->
            org.junit.Assert.assertTrue(next <= previous && previous - next < 0.05f)
        }
        assertEquals(1f, usageAlpha(-0.1f), 0f)
        assertEquals(0f, usageAlpha(1f), 0f)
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
    fun `history totals do not inflate the current input water level`() {
        val stats = requireNotNull(listOf(detailedMessage, detailedMessage.copy()).conversationNerdStats())
        val data = FabUsage(250, 1000, stats, false, true, true, {})
        assertEquals(0.25f, requireNotNull(data.fraction), 0.001f)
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
    fun `missing input after compression does not invent a percentage`() {
        val data = FabUsage(null, 1000, null, false, false, false, {})
        assertEquals(null, data.fraction)
    }
}

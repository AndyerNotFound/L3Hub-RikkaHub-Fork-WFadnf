package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import me.rerere.rikkahub.ui.components.message.conversationNerdStats
import androidx.compose.ui.test.junit4.createComposeRule
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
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
    fun `missing input after compression does not invent a percentage`() {
        val data = FabUsage(null, 1000, null, false, false, false, {})
        assertEquals(null, data.fraction)
    }
}

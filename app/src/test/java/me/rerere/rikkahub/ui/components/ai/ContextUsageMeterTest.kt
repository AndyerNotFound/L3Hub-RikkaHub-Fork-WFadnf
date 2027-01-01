package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.message.conversationNerdStats
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.TopBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ContextUsageMeterTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `usage button shows the last request and routes tap and hold separately`() {
        var taps = 0
        var holds = 0
        compose.setContent {
            MaterialTheme {
                ChatUsageButton(
                    usage = FabUsage(input = 250, limit = 1000, running = false),
                    visible = true,
                    dashboard = updateTransition(ChatQuotaView.Hidden),
                    onToggle = { taps++ },
                    onShowStats = { holds++ },
                )
            }
        }
        val button = compose.onNode(hasClickAction())
        button.assertTextContains("25%")
        button.performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(0, taps)
            assertEquals(1, holds)
        }
        button.performClick()
        compose.runOnIdle { assertEquals(1, taps) }
    }

    @Test
    fun `usage button falls back to an icon before any reading arrives`() {
        val title = RuntimeEnvironment.getApplication().getString(R.string.usage_conversation)
        compose.setContent {
            MaterialTheme {
                ChatUsageButton(
                    usage = null,
                    visible = true,
                    dashboard = updateTransition(ChatQuotaView.Hidden),
                    onToggle = {},
                    onShowStats = {},
                )
            }
        }
        compose.onNodeWithContentDescription(title).assertExists()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun `a narrow title yields space to the usage action and recovers it on exit`() {
        val visible = mutableStateOf(false)
        // 即使 Robolectric 按每个字符 1px 测量，标题也要占满可用宽度。
        val title = "Long conversation title ".repeat(20)
        val settings = Settings.dummy()
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        TopBar(
                            conversationTitle = title,
                            subtitle = "Subtitle",
                            status = ChatStatus.Done,
                            hasMessages = true,
                            onShowFolderPicker = {},
                            onExport = {},
                            onDelete = {},
                            onToggleDetails = {},
                            usageAction = {
                                ChatUsageButton(
                                    usage = FabUsage(input = 100, limit = 100, running = false),
                                    visible = visible.value,
                                    dashboard = updateTransition(ChatQuotaView.Hidden),
                                    onToggle = {},
                                    onShowStats = {},
                                )
                            },
                        )
                    }
                }
            }
        }
        fun titleEnd() = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.right
        val clock = compose.mainClock
        fun checkActions(count: Int) = compose.onAllNodes(hasClickAction()).assertCountEquals(count)

        // 时钟推进不代表 Android 已重排。按实际让位的第一帧开始检查点击目标。
        fun transition(show: Boolean, start: Float): List<Float> {
            compose.runOnIdle { visible.value = show }
            return List(20) {
                clock.advanceTimeByFrame()
                compose.waitForIdle()
                val end = titleEnd()
                if (end != start) checkActions(if (show) 2 else 1)
                end
            }
        }

        val full = titleEnd()
        checkActions(1)
        clock.autoAdvance = false
        val entering = transition(show = true, start = full)
        clock.advanceTimeBy(600)
        val compact = titleEnd()
        checkActions(2)
        assertTrue("Enter: $full -> $entering -> $compact", entering.any { compact < it && it < full })
        assertTrue(compact <= compose.onNodeWithText("100%").fetchSemanticsNode().boundsInRoot.left)
        val leaving = transition(show = false, start = compact)
        assertTrue("Exit: $compact -> $leaving -> $full", leaving.any { compact < it && it < full })
        clock.advanceTimeBy(600)
        assertEquals(full, titleEnd(), 1f)
        checkActions(1)
    }

    private val usage = TokenUsage(promptTokens = 250, completionTokens = 128, cachedTokens = 100)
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
        val data = FabUsage(
            input = 250, limit = 1000, running = false,
            cachedInput = usage.cachedTokens, output = 128, outputLimit = 256,
        )
        assertEquals(200, stats.total.cachedTokens)
        assertEquals(0.1f, requireNotNull(data.cachedFraction), 0.001f)
        assertEquals(data.fraction, data.copy(cachedInput = 300).cachedFraction)
        assertEquals(0f, requireNotNull(data.copy(cachedInput = -1).cachedFraction), 0f)
        assertNull(data.copy(input = null).cachedFraction)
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
        val data = FabUsage(input = null, limit = 0, running = false, output = 150, outputLimit = 100)
        assertNull(data.fraction)
        assertEquals(1f, requireNotNull(data.outputFraction), 0f)
        assertEquals(0f, requireNotNull(data.copy(output = -1).outputFraction), 0f)
        assertNull(data.copy(outputLimit = 0).outputFraction)
        assertNull(data.copy(output = null).outputFraction)
    }

    @Test
    fun `missing input after compression does not invent a percentage`() {
        val data = FabUsage(input = null, limit = 1000, running = false)
        assertEquals(null, data.fraction)
    }
}
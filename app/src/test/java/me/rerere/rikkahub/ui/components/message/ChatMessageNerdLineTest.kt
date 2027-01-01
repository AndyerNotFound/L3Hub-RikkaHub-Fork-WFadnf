package me.rerere.rikkahub.ui.components.message

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatMessageNerdLineTest {
    @get:Rule
    val compose = createComposeRule()

    private val message = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = emptyList(),
        usage = TokenUsage(promptTokens = 100, completionTokens = 20),
        generationTimeMs = 2_000,
        firstTokenTimeMs = 840,
        stepCount = 2,
        costTracked = true,
    )

    @Test
    fun `detailed metrics average across steps and omit context numbers`() {
        host {
            ChatMessageNerdLine(message = message)
        }

        compose.onNodeWithText("TTFT 420ms").assertExists()
        compose.onNodeWithText("TPS 10.0 tok/s").assertExists()
        compose.onNodeWithText("Latency 1.4s").assertExists()
        compose.onNodeWithText("TPOT 100ms").assertExists()
        compose.onNodeWithText("2 steps").assertExists()
        compose.onNodeWithText("100 ctx", substring = true).assertDoesNotExist()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `both metric rows open the same usage dashboard once per tap`() {
        var opens = 0
        host { ChatMessageNerdLine(message = message, onClick = { opens++ }) }

        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNodeWithText("TTFT 420ms", useUnmergedTree = true).performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, opens) }
        compose.onNodeWithText("2 steps", useUnmergedTree = true).performTouchInput { click() }
        compose.runOnIdle { assertEquals(2, opens) }
    }

    @Test
    fun `multi step rates are arithmetic averages over steps`() {
        host {
            ChatMessageNerdLine(
                message = message.copy(
                    usage = TokenUsage(promptTokens = 100, completionTokens = 30),
                    generationTimeMs = 3_000,
                    firstTokenTimeMs = 300,
                    firstTokenSteps = 1,
                    stepTpsSum = 40.0,
                    stepTpotSum = 150.0,
                    stepRateCount = 2,
                )
            )
        }

        compose.onNodeWithText("TTFT 300ms").assertExists()
        compose.onNodeWithText("TPS 20.0 tok/s").assertExists()
        compose.onNodeWithText("Latency 1.8s").assertExists()
        compose.onNodeWithText("TPOT 75ms").assertExists()
    }

    @Test
    fun `token stats accumulate across conversation history`() {
        val first = message.copy(
            usage = TokenUsage(promptTokens = 100, completionTokens = 10, cachedTokens = 20),
            generationTimeMs = 1_000,
            firstTokenTimeMs = 200,
            firstTokenSteps = 1,
            stepTpsSum = 10.0,
            stepTpotSum = 100.0,
            stepRateCount = 1,
            stepCount = 1,
            costTracked = true,
        )
        val second = message.copy(
            usage = TokenUsage(promptTokens = 50, completionTokens = 20, cachedTokens = 5),
            generationTimeMs = 1_000,
            firstTokenTimeMs = 400,
            firstTokenSteps = 1,
            stepTpsSum = 20.0,
            stepTpotSum = 50.0,
            stepRateCount = 1,
            stepCount = 1,
            costTracked = true,
        )
        host {
            ChatMessageNerdLine(messages = listOf(first, second))
        }

        compose.onNodeWithText("TTFT 300ms").assertExists()
        compose.onNodeWithText("TPS 15.0 tok/s").assertExists()
        compose.onNodeWithText("Latency 1.3s").assertExists()
        compose.onNodeWithText("TPOT 75ms").assertExists()
        compose.onNodeWithText("Cached 25").assertExists()
        compose.onNodeWithText("Total 180").assertExists()
    }

    private fun conversation(vararg messages: UIMessage) = Conversation(
        assistantId = Uuid.random(),
        messageNodes = messages.map { it.toMessageNode() },
    )

    @Test
    fun `usage board puts token destination beside stats and shows performance`() {
        host {
            ConversationUsageDetails(
                conversation = conversation(message),
                inputLimit = 1_000,
            )
        }

        compose.onNodeWithText("100 / 1K · 10%").assertExists()
        compose.onNodeWithText("Token usage").assertExists()
        compose.onNodeWithText("Stats").assertExists()
        compose.onNodeWithText("TTFT").assertExists()
        compose.onNodeWithText("TPS").assertExists()
        compose.onNodeWithText("Latency").assertExists()
        compose.onNodeWithText("TPOT").assertExists()
        compose.onNodeWithText("420ms").assertExists()
        compose.onNodeWithText("10.0 tok/s").assertExists()
        compose.onNodeWithText("1.4s").assertExists()
        compose.onNodeWithText("100ms").assertExists()
    }

    @Test
    fun `pie separates cached input and remaining from output and historical totals`() {
        val measured = message.copy(
            usage = TokenUsage(promptTokens = 900, completionTokens = 800),
            lastUsage = TokenUsage(promptTokens = 350, cachedTokens = 120, completionTokens = 300),
        )
        host(Settings(providers = emptyList(), displaySetting = DisplaySetting(usagePieChart = true))) {
            ConversationUsageDetails(conversation(measured), inputLimit = 500)
        }

        compose.onNodeWithText("350 / 500 · 70%").assertExists()
        compose.onNodeWithText("120").assertExists()
        compose.onNodeWithText("Uncached input").assertExists()
        compose.onNodeWithText("230").assertExists()
        compose.onNodeWithText("Remaining").assertExists()
        compose.onNodeWithText("150").assertExists()
        compose.onNodeWithText("350 in / 300 out").assertExists()
        compose.onNodeWithText("900").assertExists()
        compose.onNodeWithText("800").assertExists()
    }

    @Test
    fun `compression hides stale context and destinations but preserves totals`() {
        val checkpoint = UIMessage.user("summary").copy(isContextCheckpoint = true)
        host {
            ConversationUsageDetails(conversation(message, checkpoint), inputLimit = 500)
        }

        compose.onNodeWithText("%", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Token usage").assertDoesNotExist()
        compose.onNodeWithText("Stats").assertExists()
        compose.onNodeWithText("Total output").assertExists()
    }

    @Test
    fun `zero input is measured even when there is no cumulative record yet`() {
        val measured = message.copy(usage = null, lastUsage = TokenUsage(completionTokens = 900))
        host {
            ConversationUsageDetails(conversation(measured), inputLimit = 500)
        }

        compose.onNodeWithText("0 / 500 · 0%").assertExists()
        compose.onNodeWithText("0 in / 900 out").assertExists()
        compose.onNodeWithText("Stats").assertDoesNotExist()
    }

    @Test
    fun `missing input limit leaves the measured count without a capacity chart`() {
        host(Settings(providers = emptyList(), displaySetting = DisplaySetting(usagePieChart = true))) {
            ConversationUsageDetails(conversation(message), inputLimit = null)
        }

        compose.onNodeWithText(" / 1K", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Remaining").assertDoesNotExist()
        compose.onNodeWithText("Uncached input").assertDoesNotExist()
        compose.onNodeWithText("100 in / 20 out").assertExists()
    }

    @Test
    fun `old messages without first token timing keep decode metrics only`() {
        host {
            ChatMessageNerdLine(message = message.copy(firstTokenTimeMs = null))
        }

        compose.onNodeWithText("TPS 10.0 tok/s").assertExists()
        compose.onNodeWithText("TPOT 100ms").assertExists()
        compose.onNodeWithText("Latency", substring = true).assertDoesNotExist()
        compose.onNodeWithText("TTFT", substring = true).assertDoesNotExist()
    }

    @Test
    fun `message without usage renders no metric line`() {
        host {
            ChatMessageNerdLine(message = message.copy(usage = null), onClick = {})
        }

        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.onNodeWithText("TTFT", substring = true).assertDoesNotExist()
        compose.onNodeWithText("TPS", substring = true).assertDoesNotExist()
    }

    private fun host(
        settings: Settings = Settings(providers = emptyList()),
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    Column(Modifier.width(360.dp)) { content() }
                }
            }
        }
    }
}

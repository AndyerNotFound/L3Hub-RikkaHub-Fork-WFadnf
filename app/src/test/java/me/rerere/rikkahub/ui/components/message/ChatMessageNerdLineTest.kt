package me.rerere.rikkahub.ui.components.message

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    @Test
    fun `usage board puts token destination beside stats and shows performance`() {
        host {
            ConversationUsageDetails(
                messages = listOf(message),
                contextLength = 1_000,
            )
        }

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
            ChatMessageNerdLine(message = message.copy(usage = null))
        }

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

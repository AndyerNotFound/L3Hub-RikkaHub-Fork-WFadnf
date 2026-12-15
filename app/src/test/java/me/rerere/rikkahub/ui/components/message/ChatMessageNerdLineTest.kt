package me.rerere.rikkahub.ui.components.message

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ai.ContextUsageMeter
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
        costTracked = true,
    )

    @Test
    fun `click delegates once without opening message details`() {
        var openings = 0
        host {
            ChatMessageNerdLine(message = message, onShowConversationUsage = { openings++ })
        }

        compose.onNode(hasClickAction()).performClick()

        compose.runOnIdle { assertEquals(1, openings) }
        val title = RuntimeEnvironment.getApplication().getString(R.string.chat_message_usage_title)
        compose.onNodeWithText(title).assertDoesNotExist()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
    }

    @Test
    fun `message statistics and context meter use the same action`() {
        var openings = 0
        val openUsage: () -> Unit = { openings++ }
        host {
            ContextUsageMeter(
                usage = message.usage,
                maxTokens = 1_000,
                onShowUsage = openUsage,
            )
            ChatMessageNerdLine(message = message, onShowConversationUsage = openUsage)
        }

        compose.onAllNodes(hasClickAction()).assertCountEquals(2)
        compose.onAllNodes(hasClickAction())[0].performClick()
        compose.runOnIdle { assertEquals(1, openings) }
        compose.onAllNodes(hasClickAction())[1].performClick()
        compose.runOnIdle { assertEquals(2, openings) }
    }

    @Test
    fun `following tracks and token header share one click target`() {
        var openings = 0
        host {
            ContextUsageMeter(
                usage = message.usage,
                maxTokens = 1_000,
                latestMessage = message,
                onShowUsage = { openings++ },
            )
        }
        compose.onNodeWithText("Input", useUnmergedTree = true).assertExists()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNode(hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(1, openings) }
    }

    @Test
    fun `recomposition uses the current conversation action`() {
        var firstOpenings = 0
        var currentOpenings = 0
        val action = mutableStateOf<() -> Unit>({ firstOpenings++ })
        host {
            ChatMessageNerdLine(message = message, onShowConversationUsage = action.value)
        }

        compose.runOnIdle { action.value = { currentOpenings++ } }
        compose.onNode(hasClickAction()).performClick()

        compose.runOnIdle {
            assertEquals(0, firstOpenings)
            assertEquals(1, currentOpenings)
        }
    }

    @Test
    fun `message without usage has no clickable statistics`() {
        host {
            ChatMessageNerdLine(
                message = message.copy(usage = null),
                onShowConversationUsage = { error("No usage entry should exist") },
            )
        }

        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `disabled statistics keep the conversation usage entry hidden`() {
        host(Settings(providers = emptyList(), displaySetting = DisplaySetting(showTokenUsage = false))) {
            ChatMessageNerdLine(
                message = message,
                onShowConversationUsage = { error("Hidden statistics must not be clickable") },
            )
        }

        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    private fun host(
        settings: Settings = Settings(providers = emptyList()),
        content: @Composable () -> Unit,
    ) {
        val navigator = Navigator(mutableListOf())
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings, LocalNavController provides navigator) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    Column(Modifier.width(360.dp)) { content() }
                }
            }
        }
    }
}

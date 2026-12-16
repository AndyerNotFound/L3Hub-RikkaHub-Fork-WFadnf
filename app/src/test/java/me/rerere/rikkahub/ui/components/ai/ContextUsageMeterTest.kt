package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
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
    private val limitWarning = "Input limit reached. Compress the history or start a new conversation"

    @Test
    fun `bar places input and output on two lines with independent percentages`() {
        host {
            ContextUsageMeter(usage = usage, maxTokens = 1_000, onShowUsage = {})
        }

        val input = compose.onNodeWithText("Input", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val output = compose.onNodeWithText("Output", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(output.top > input.top)
        compose.onNodeWithText("250 / 1000 · 25%", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("128 / 65536 · 0%", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `docked bars leave both numbers outside the FAB at narrow phone width`() {
        host(width = 320) {
            ContextUsageMeter(
                usage = usage,
                maxTokens = 1_000,
                onShowUsage = {},
                fabOverlap = 1f,
                speedIndicator = { Box(Modifier.size(30.dp)) },
            )
        }

        val input = compose.onNodeWithContentDescription(
            "Input, 250 / 1000 · 25%", useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        val output = compose.onNodeWithContentDescription(
            "Output, 128 / 65536 · 0%", useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        assertTrue(output.top > input.top)
        assertTrue(input.right <= 240.dp && output.right <= 240.dp)
        compose.onNodeWithText("Input", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("250 · 25%", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `custom output limit changes output percentage without changing input`() {
        host {
            ContextUsageMeter(
                usage = usage,
                maxTokens = 1_000,
                maxOutputTokens = 512,
                onShowUsage = {},
            )
        }

        compose.onNodeWithContentDescription(
            "Input, 250 / 1000 · 25%", useUnmergedTree = true,
        ).assertExists()
        compose.onNodeWithContentDescription(
            "Output, 128 / 512 · 25%", useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun `clicking the meter opens usage once`() {
        var openings = 0
        host {
            ContextUsageMeter(usage = usage, maxTokens = 1_000, onShowUsage = { openings++ })
        }

        compose.onNode(hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(1, openings) }
    }

    @Test
    fun `missing usage hides the meter`() {
        host {
            ContextUsageMeter(usage = null, maxTokens = 1_000, onShowUsage = {})
        }

        compose.onNodeWithContentDescription(
            "Input, 0 / 1000 · 0%", useUnmergedTree = true,
        ).assertDoesNotExist()
        compose.onNodeWithContentDescription(
            "Output, 0 / 65536 · 0%", useUnmergedTree = true,
        ).assertDoesNotExist()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `bar does not show MAX warning when only input plus output reaches MAX`() {
        host {
            ContextUsageMeter(
                usage = TokenUsage(promptTokens = 700, completionTokens = 400),
                maxTokens = 1_000,
                onShowUsage = {},
            )
        }

        compose.onNodeWithText(limitWarning).assertDoesNotExist()
    }

    @Test
    fun `docked bar does not show MAX warning when only input plus output reaches MAX`() {
        host {
            ContextUsageMeter(
                fabOverlap = 1f,
                usage = TokenUsage(promptTokens = 700, completionTokens = 400),
                maxTokens = 1_000,
                onShowUsage = {},
            )
        }

        compose.onNodeWithText(limitWarning).assertDoesNotExist()
    }

    @Test
    fun `bar shows MAX warning when input reaches MAX with no output`() {
        host {
            ContextUsageMeter(
                usage = TokenUsage(promptTokens = 1_000),
                maxTokens = 1_000,
                onShowUsage = {},
            )
        }

        compose.onNodeWithText(limitWarning).assertExists()
    }

    @Test
    fun `docked bar shows MAX warning when input reaches MAX with no output`() {
        host {
            ContextUsageMeter(
                fabOverlap = 1f,
                usage = TokenUsage(promptTokens = 1_000),
                maxTokens = 1_000,
                onShowUsage = {},
            )
        }

        compose.onNodeWithText(limitWarning).assertExists()
    }

    @Test
    fun `brief mode shows the tracks without detailed metrics`() {
        host {
            ContextUsageMeter(
                usage = usage,
                maxTokens = 1_000,
                latestMessage = detailedMessage,
                detailed = false,
                onShowUsage = {},
            )
        }

        compose.onNodeWithText("Input", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("TTFT", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
    }

    @Test
    fun `detailed mode keeps metrics inside the same clickable surface`() {
        host {
            ContextUsageMeter(
                usage = usage,
                maxTokens = 1_000,
                latestMessage = detailedMessage,
                detailed = true,
                onShowUsage = {},
            )
        }

        compose.onNodeWithText("TTFT 420ms", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("TPS 64.0 tok/s", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Latency 1.4s", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("TPOT 16ms", useUnmergedTree = true).assertExists()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
    }

    @Test
    fun `docked detailed metrics stay left of the FAB`() {
        host(width = 320) {
            ContextUsageMeter(
                usage = usage,
                maxTokens = 1_000,
                latestMessage = detailedMessage,
                detailed = true,
                fabOverlap = 1f,
                onShowUsage = {},
            )
        }

        val ttft = compose.onNodeWithText("TTFT 420ms", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(ttft.right <= 240.dp)
    }

    private fun host(width: Int = 360, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(
                LocalSettings provides Settings(
                    providers = emptyList(),
                    displaySetting = DisplaySetting(binaryUnits = false),
                ),
            ) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    Box(Modifier.width(width.dp)) { content() }
                }
            }
        }
    }
}

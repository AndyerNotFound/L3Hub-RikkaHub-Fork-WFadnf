package me.rerere.rikkahub.ui.pages.setting

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner[IP]lass)
@Config(sdk = [35], application = Application[IP]lass, qualifiers = "w480dp-h960dp-mdpi")
class ProviderOpenAgwCardTest {
    @get:Rule
    val compose = createComposeRule()

    private fun setCard(provider: ProviderSetting) {
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    ProviderOpenAgwCard(
                        provider = provider,
                        group = null,
                        proxyUrl = null,
                        maximum = 10,
                        lockedUntil = null,
                        onClick = {},
                        onToggleEnabled = {},
                        onTest = {},
                        onDelete = {},
                    )
                }
            }
        }
    }

    @Test
    fun responsesChipUsesPlainTextWithoutEmoji() {
        setCard(
            ProviderSetting.OpenAI(
                name = "Relay",
                useResponseApi = true,
                models = listOf(Model(modelId = "gpt-4o", displayName = "GPT-4o")),
            )
        )

        compose.onNodeWithText(
            text = "Responses",
            substring = false,
            ignoreCase = false,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNodeWithText(
            text = "⚡",
            substring = true,
            ignoreCase = false,
            useUnmergedTree = true,
        ).assertDoesNotExist()
        compose.onNodeWithText(
            text = "⚡Responses",
            substring = false,
            ignoreCase = false,
            useUnmergedTree = true,
        ).assertDoesNotExist()
    }

    @Test
    fun responsesChipIsHiddenWhenResponsesApiDisabled() {
        setCard(ProviderSetting.OpenAI(name = "Relay", useResponseApi = false))

        compose.onNodeWithText(
            text = "Responses",
            substring = false,
            ignoreCase = false,
            useUnmergedTree = true,
        ).assertDoesNotExist()
    }
}

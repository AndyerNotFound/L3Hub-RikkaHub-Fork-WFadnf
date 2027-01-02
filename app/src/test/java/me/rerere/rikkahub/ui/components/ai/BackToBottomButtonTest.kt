package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class BackToBottomButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun visibleButtonExpandsLikeSendAndOnlyClicksWhileShown() {
        val visible = mutableStateOf(false)
        var clicks = 0
        compose.setContent {
            CompositionLocalProvider(
                LocalSettings provides Settings.dummy(),
                LocalAnimationsEnabled provides true,
            ) {
                MaterialTheme {
                    Box(Modifier.size(100.dp)) {
                        BackToBottomButton(
                            visible = visible.value,
                            onClick = { clicks++ },
                            hazeState = null,
                        )
                    }
                }
            }
        }
        val button = compose.onNodeWithTag("chat_back_to_bottom")
        button.assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { visible.value = true }
        compose.mainClock.advanceTimeByFrame()
        button.assertExists()
        compose.mainClock.advanceTimeBy(300)
        compose.runOnIdle {
            assertEquals(
                with(compose.density) { 36.dp.toPx() },
                compose.onNodeWithTag("chat_back_to_bottom").fetchSemanticsNode().size.width,
                1f,
            )
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        button.performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
        compose.runOnIdle { visible.value = false }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        button.assertDoesNotExist()
    }
}

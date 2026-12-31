package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.rerere.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RenameConversationFormTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun titleFieldContainsOnlyTheRegenerateAction() {
        val label = RuntimeEnvironment.getApplication().getString(R.string.chat_page_regenerate_title)
        var calls = 0
        compose.setContent {
            MaterialTheme {
                RenameConversationForm(
                    title = "Draft",
                    onTitleChange = {},
                    onRegenerate = { calls++ },
                )
            }
        }
        val app = RuntimeEnvironment.getApplication()
        compose.onNodeWithText(app.getString(R.string.chat_page_cancel)).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.chat_page_save)).assertDoesNotExist()
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }
}

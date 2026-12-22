package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.uuid.Uuid
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class HomeConversationHeaderTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun changingSelectionUpdatesPinTargetsAndClearingRestoresFilters() {
        val selection = ConversationSelection()
        val pinned = Conversation(assistantId = Uuid.random(), messageNodes = emptyList(), isPinned = true)
        val other = pinned.copy(id = Uuid.random(), isPinned = false)
        val changes = mutableListOf<Uuid>()
        val context = RuntimeEnvironment.getApplication()
        val unread = context.getString(R.string.home_page_unread)
        val pin = context.getString(R.string.pin_chat)
        val unpin = context.getString(R.string.unpin_chat)
        compose.setContent {
            MaterialTheme {
                HomeConversationHeader(
                    selection = selection,
                    generatingIds = emptySet(),
                    onPin = { changes += it.id },
                    onArchive = {},
                    filter = HomeFilter(),
                    onFilterChange = {},
                    onOpenFilter = {},
                )
            }
        }

        compose.onNodeWithText(unread).assertIsDisplayed()
        compose.runOnIdle { selection.toggle(pinned) }
        compose.onNodeWithContentDescription(unpin).assertIsDisplayed()
        compose.runOnIdle { selection.toggle(other) }
        compose.onNodeWithContentDescription(pin).performClick()
        compose.runOnIdle {
            assertEquals(listOf(other.id), changes)
            assertFalse(selection.active)
        }
        compose.onNodeWithContentDescription(pin).assertDoesNotExist()
        compose.onNodeWithText(unread).assertIsDisplayed()
    }
}

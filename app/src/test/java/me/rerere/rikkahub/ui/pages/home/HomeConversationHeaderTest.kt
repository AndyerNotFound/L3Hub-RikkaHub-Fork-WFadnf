package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun changingSelectionUpdatesPinTargetsAndClearingRestoresFilters() {
        val selection = ConversationSelection()
        val pinned = Conversation(assistantId = Uuid.random(), messageNodes = emptyList(), isPinned = true)
        val other = pinned.copy(id = Uuid.random(), isPinned = false)
        val changes = mutableListOf<Uuid>()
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

        compose.onNodeWithContentDescription(unread).assertIsDisplayed()
        compose.runOnIdle { selection.toggle(pinned) }
        compose.onNodeWithContentDescription(unpin).assertIsDisplayed()
        compose.runOnIdle { selection.toggle(other) }
        compose.onNodeWithContentDescription(pin).performClick()
        compose.runOnIdle {
            assertEquals(listOf(other.id), changes)
            assertFalse(selection.active)
        }
        compose.onNodeWithContentDescription(pin).assertDoesNotExist()
        compose.onNodeWithContentDescription(unread).assertIsDisplayed()
    }

    @Test
    fun iconControlsKeepSortPressGestureAndFilterActions() {
        val selection = ConversationSelection()
        var filter by mutableStateOf(HomeFilter())
        var openedFilter = 0
        compose.setContent {
            MaterialTheme {
                HomeConversationHeader(
                    selection = selection,
                    generatingIds = emptySet(),
                    onPin = {},
                    onArchive = {},
                    filter = filter,
                    onFilterChange = { filter = it },
                    onOpenFilter = { openedFilter++ },
                )
            }
        }

        val sortDescending = context.getString(R.string.home_page_by_time) + " · " +
            context.getString(R.string.home_page_descending)
        compose.onNodeWithContentDescription(sortDescending).performClick()
        compose.runOnIdle { assertEquals(HomeFilter(byFolder = true), filter) }

        val sortFolderDescending = context.getString(R.string.home_page_by_folder) + " · " +
            context.getString(R.string.home_page_descending)
        compose.onNodeWithContentDescription(sortFolderDescending).performTouchInput {
            advanceEventTime(600L)
            longClick()
        }
        compose.runOnIdle { assertEquals(HomeFilter(byFolder = true, ascending = true), filter) }

        val filterLabel = context.getString(R.string.home_page_filter)
        compose.onNodeWithContentDescription(filterLabel).assertIsNotSelected().performClick()
        compose.runOnIdle { assertEquals(1, openedFilter) }

        val unread = context.getString(R.string.home_page_unread)
        compose.onNodeWithContentDescription(unread).assertIsNotSelected().performClick()
        compose.runOnIdle { assertEquals(HomeFilter(byFolder = true, ascending = true, unreadOnly = true), filter) }
        compose.onNodeWithContentDescription(unread).assertIsSelected()
    }
}

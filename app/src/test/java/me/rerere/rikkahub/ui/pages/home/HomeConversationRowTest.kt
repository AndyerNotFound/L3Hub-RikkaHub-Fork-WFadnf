package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.time.Instant
import kotlin.uuid.Uuid
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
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
class HomeConversationRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showingSubAgentsDoesNotChangeTheTimelineOrOtherFilters() {
        val initial = HomeFilter()
        assertFalse(initial.showSubAgentConversations)
        val visible = initial.copy(showSubAgentConversations = true)
        assertEquals(true, visible.filtered)
        assertEquals(true, visible.recentOnly)
        assertFalse(visible.copy(history = true).recentOnly)
        assertFalse(visible.copy(unreadOnly = true).recentOnly)
    }

    @Test
    fun selectionSlidesOnlyContentAndShowsDecorativeCheckboxes() {
        val selection = ConversationSelection()
        val instant = Instant.parse("2026-06-01T12:00:00Z")
        val conversation = Conversation(
            assistantId = Uuid.random(),
            title = "Selection row",
            messageNodes = emptyList(),
            createAt = instant,
            updateAt = instant,
        )
        val settings = Settings.dummy()
        val parentId = mutableStateOf<Uuid?>(null)
        val badge = RuntimeEnvironment.getApplication().getString(R.string.sub_agent_badge)
        compose.setContent {
            MaterialTheme {
                val progress = animateFloatAsState(
                    targetValue = if (selection.active) 1f else 0f,
                    animationSpec = rememberSlideSpec(),
                    label = "testHomeSelectionSlide",
                )
                HomeConversationRow(
                    conversation = conversation.copy(parentConversationId = parentId.value),
                    settings = settings,
                    generating = false,
                    badge = ChatStatus.Done,
                    selected = false,
                    onOpen = {},
                    selection = selection,
                    selectionProgress = progress,
                    onTogglePinned = {},
                    onToggleArchive = {},
                    onRegenerateTitle = {},
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText(badge, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { parentId.value = Uuid.random() }
        compose.onNodeWithText(badge, useUnmergedTree = true).assertExists()
        val rowBefore = bounds("homeConversationRow")
        val titleBefore = bounds("homeConversationTitle").left
        compose.onNodeWithText(conversation.title).assertIsNotSelected()
        compose.onNodeWithTag("homeConversationCheckbox").assertDoesNotExist()

        compose.runOnIdle { selection.toggle(conversation) }
        compose.mainClock.advanceTimeBy(1000L)
        val rowAfter = bounds("homeConversationRow")
        assertEquals(rowBefore, rowAfter)
        assertEquals(40f, bounds("homeConversationTitle").left - titleBefore, 1f)
        compose.onNodeWithText(conversation.title).assertIsOn()
        compose.onNodeWithTag("homeConversationCheckbox").assertExists()

        compose.onNodeWithText(conversation.title).performClick()
        compose.mainClock.advanceTimeBy(1000L)
        compose.runOnIdle { assertFalse(selection.active) }
        compose.onNodeWithTag("homeConversationCheckbox").assertDoesNotExist()
        assertEquals(titleBefore, bounds("homeConversationTitle").left, 1f)
    }
}

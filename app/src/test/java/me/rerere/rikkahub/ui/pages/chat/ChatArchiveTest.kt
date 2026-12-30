package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.chrisbanes.haze.rememberHazeState
import kotlin.uuid.Uuid
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatArchiveTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `tap renames and holding selects folder without triggering a rename`() {
        val status = mutableStateOf(ChatStatus.Done)
        val actions = mutableListOf<String>()
        val settings = Settings.dummy()
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                MaterialTheme {
                    TopBar(
                        subtitle = "Archived",
                        conversationTitle = if (status.value == ChatStatus.Archived) "Achieve" else "Work",
                        status = status.value,
                        hasMessages = true,
                        isSubAgent = true,
                        onRename = { actions += "title" },
                        onShowFolderPicker = { actions += "folder" },
                        onExport = {},
                        onDelete = {},
                        onToggleDetails = {},
                    )
                }
            }
        }
        val badge = RuntimeEnvironment.getApplication().getString(R.string.sub_agent_badge)
        compose.onNodeWithText(badge, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Work").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(600L)
        compose.runOnIdle { assertEquals(listOf("title"), actions) }
        compose.onNodeWithText("Work").performTouchInput { advanceEventTime(600L); longClick() }
        compose.runOnIdle {
            assertEquals(listOf("title", "folder"), actions)
            status.value = ChatStatus.Archived
        }
        compose.onNodeWithText("Achieve").assertIsEnabled().performTouchInput { advanceEventTime(600L); longClick() }
        compose.runOnIdle { assertEquals(listOf("title", "folder"), actions) }
    }

    @Test
    fun `status ignores other chats global errors and stale errors from a previous turn`() {
        val id = Uuid.random()
        val failure = ChatError(error = IllegalStateException(), conversationId = id, timestamp = 100L)
        val unrelated = listOf(
            failure.copy(conversationId = null),
            failure.copy(conversationId = Uuid.random()),
            failure.copy(timestamp = 99L),
        )
        fun status(archived: Boolean = false, running: Boolean = false, errors: List<ChatError> = unrelated) =
            chatStatus(id, archived, running, generationStartedAt = 100L, errors = errors)

        assertEquals(ChatStatus.Done, status())
        assertEquals(ChatStatus.Failed, status(errors = unrelated + failure))
        assertEquals(ChatStatus.Running, status(running = true, errors = listOf(failure)))
        assertEquals(ChatStatus.Archived, status(archived = true, running = true, errors = listOf(failure)))
    }

    @Test
    fun `virtual folders cannot collide with unfiled real folders or a different assistant`() {
        val assistant = Uuid.random()
        val archive = ConversationListItem.FolderHeader(null, "Achieve", 1, archiveOf = assistant)
        val sameName = ConversationListItem.FolderHeader(Uuid.random(), "Achieve", 1)
        val unfiled = ConversationListItem.FolderHeader(null, "Unfiled", 1)
        val other = archive.copy(archiveOf = Uuid.random())
        assertEquals(4, setOf(archive.sectionKey, sameName.sectionKey, unfiled.sectionKey, other.sectionKey).size)
        assertEquals(archive.sectionKey, archive.copy(count = 2).sectionKey)
    }

    @Test
    fun `entry and title prioritize archive then pending then draft over generation state`() {
        assertEquals(ChatStatus.Archived, ChatStatus.Archived.forDisplay(awaiting = true, editing = true))
        for (status in listOf(ChatStatus.Done, ChatStatus.Running, ChatStatus.Failed)) {
            assertEquals(ChatStatus.Awaiting, status.forDisplay(awaiting = true, editing = true))
            assertEquals(ChatStatus.Editing, status.forDisplay(awaiting = false, editing = true))
            assertEquals(status, status.forDisplay(awaiting = false, editing = false))
        }
    }
}

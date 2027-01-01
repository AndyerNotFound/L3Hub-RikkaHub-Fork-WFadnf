package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatFolderPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private val current = Assistant(name = "Current")
    private val other = Assistant(name = "Other")
    private val home = Folder(assistantId = current.id, name = "Home")
    private val target = Folder(assistantId = other.id, name = "Work")
    private val otherFolders = MutableStateFlow<List<Folder>?>(null)
    private val picker = ChatFolderPickerState()
    private val moves = mutableListOf<Pair<Uuid, Uuid?>>()

    @Test
    fun `changing tabs only browses and never leaves the old rows under a loading tab`() {
        host()
        compose.onNodeWithText(current.name).assertIsSelected()
        compose.onNodeWithText(home.name).assertIsSelected()
        compose.onNodeWithText(other.name).performClick()
        compose.onNodeWithText(other.name).assertIsSelected()
        compose.onNodeWithText(home.name).assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(picker.visible)
            assertTrue(moves.isEmpty())
            otherFolders.value = listOf(target)
        }
        compose.onNodeWithText(target.name).assertIsNotSelected().performClick()
        compose.runOnIdle {
            assertFalse(picker.visible)
            picker.commit { error("A second tap during dismissal must be ignored") }
            assertEquals(listOf(other.id to target.id), moves)
        }
    }

    @Test
    fun `unfiled is selected only for the owning assistant and can move to an empty tab`() {
        val unfiled = RuntimeEnvironment.getApplication().getString(R.string.chat_page_folder_unfiled)
        otherFolders.value = emptyList()
        host(folderId = null)
        compose.onNodeWithText(unfiled).assertIsSelected()
        compose.onNodeWithText(other.name).performClick()
        compose.onNodeWithText(unfiled).assertIsNotSelected().performClick()
        compose.runOnIdle { assertEquals(listOf(other.id to null), moves) }
    }

    @Test
    fun `dismiss then reopen follows the conversation and ignores late results`() {
        host()
        compose.onNodeWithText(other.name).performClick()
        compose.runOnIdle { picker.dismiss() }
        compose.runOnIdle {
            otherFolders.value = listOf(target)
            picker.open()
        }
        compose.onNodeWithText(current.name).assertIsSelected()
        compose.onNodeWithText(target.name).assertDoesNotExist()
        compose.runOnIdle { assertTrue(moves.isEmpty()) }
    }

    @Test
    fun `current folder is visible even deep in a long list`() {
        val rows = List(40) { Folder(assistantId = current.id, name = "Folder $it") }
        host(folderId = rows.last().id, folders = rows)
        compose.onNodeWithText(rows.last().name).assertIsDisplayed().assertIsSelected()
    }

    @Test
    fun `long pressing a folder in another tab opens settings without moving`() {
        otherFolders.value = listOf(target)
        host()
        compose.onNodeWithText(other.name).performClick()
        compose.onNodeWithText(target.name).performTouchInput { longClick() }
        val app = RuntimeEnvironment.getApplication()
        compose.onNodeWithText(app.getString(R.string.chat_page_delete)).assertExists()
        compose.onNodeWithText(app.getString(R.string.chat_page_folder_bind_workspace)).assertExists()
        compose.onNodeWithText(app.getString(R.string.chat_page_rename)).performClick()
        compose.runOnIdle {
            assertEquals(target, picker.settings.rename)
            assertTrue(picker.visible)
            assertTrue(moves.isEmpty())
        }
        compose.onNodeWithText(app.getString(R.string.chat_page_rename)).assertDoesNotExist()
    }

    private fun host(folderId: Uuid? = home.id, folders: List<Folder> = listOf(home)) {
        picker.open()
        compose.setContent {
            // 长按菜单的表面跟着「全局特效」档位走；线上路由总会提供设置，测试宿主也要补上这一份。
            CompositionLocalProvider(LocalSettings provides Settings()) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    Column(Modifier.height(280.dp)) {
                        if (picker.visible) {
                            ChatFolderPickerContent(
                                state = picker,
                                assistants = listOf(other, current),
                                currentAssistantId = current.id,
                                currentFolderId = folderId,
                                foldersOfAssistant = { id ->
                                    if (id == current.id) flowOf(folders) else otherFolders.filterNotNull()
                                },
                                onSelectFolder = { assistantId, id -> moves.add(assistantId to id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.WorkspaceCwd
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.workspace.WorkspaceShellStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatWorkspacePwdTest {
    @get:Rule
    val compose = createComposeRule()

    private val primaryId = Uuid.random()
    private val secondaryId = Uuid.random()
    private val primary = WorkspaceEntity(
        id = primaryId.toString(), name = "Alpha", root = "/alpha",
        shellStatus = WorkspaceShellStatus.READY.name, createdAt = 0L, updatedAt = 0L,
        pathMaskEnabled = true,
    )
    private val secondary = primary.copy(id = secondaryId.toString(), name = "Beta", pathMaskEnabled = false)

    @Test
    fun `unbound and disabled workspaces leave no row`() {
        val assistant = Assistant(workspaceId = primaryId)
        val candidates = listOf(primary.copy(shellStatus = WorkspaceShellStatus.DISABLED.name), secondary)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    ChatWorkspacePwd(
                        workspaces = rememberCwdWorkspaces(assistant, candidates),
                        effectiveCwds = emptyMap(),
                        onSelect = {},
                        modifier = Modifier.testTag("pwd"),
                    )
                }
            }
        }
        compose.onNodeWithTag("pwd").assertDoesNotExist()
    }

    @Test
    fun `single workspace shows only masked path and follows save and reset`() {
        val cwds = mutableStateOf(WorkspaceCwd.effectiveCwds("/workspace/old", emptyMap(), primary.id))
        var selected: String? = null
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    ChatWorkspacePwd(listOf(primary), cwds.value, onSelect = { selected = it })
                }
            }
        }
        compose.onNodeWithText(primary.name).assertDoesNotExist()
        val original = compose.onNodeWithText("~/old").assertHasClickAction()
        val singleLineHeight = original.fetchSemanticsNode().boundsInRoot.height
        original.performClick()
        val longPath = "project/".repeat(40) + "src/main"
        compose.runOnIdle {
            assertEquals(primary.id, selected)
            cwds.value = mapOf(primary.id to longPath)
        }
        val updated = compose.onNodeWithText("~/$longPath").assertIsDisplayed()
        assertEquals(singleLineHeight, updated.fetchSemanticsNode().boundsInRoot.height, 1f)
        compose.onNodeWithText("~/old").assertDoesNotExist()
        compose.runOnIdle { cwds.value = emptyMap() }
        compose.onNodeWithText("~/").assertIsDisplayed()
    }

    @Test
    fun `narrow row keeps primary first and scrolls to the correct workspace`() {
        val assistant = Assistant(workspaceId = primaryId, workspaceIds = setOf(secondaryId))
        val cwds = mapOf(primary.id to "very/long/path/to/alpha", secondary.id to "src")
        val selections = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    ChatWorkspacePwd(
                        workspaces = rememberCwdWorkspaces(assistant, listOf(secondary, primary)),
                        effectiveCwds = cwds,
                        onSelect = { selections.add(it) },
                        modifier = Modifier.width(160.dp),
                    )
                }
            }
        }
        compose.onNodeWithText(primary.name).assertIsDisplayed().performClick()
        compose.onNodeWithText("/workspace/src").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(primary.id, secondary.id), selections) }
    }
}

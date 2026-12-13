package me.rerere.rikkahub.ui.pages.assistant

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class AssistantGridTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = Uuid.random()
    private val first = Assistant(name = "Alpha", tags = listOf(tag))
    private val second = Assistant(name = "Beta")
    private val third = Assistant(name = "Gamma", tags = listOf(tag))
    private val query = mutableStateOf("")
    private val selected = mutableStateOf(emptySet<Uuid>())
    private val width = mutableStateOf(360.dp)
    private val edits = mutableListOf<Uuid>()
    private val copies = mutableListOf<Uuid>()
    private val deletions = mutableListOf<Uuid>()

    private fun host(
        assistants: List<Assistant> = listOf(first, second, third),
        labels: List<String> = emptyList(),
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f, fontScale),
                    LocalAnimationsEnabled provides false,
                ) {
                    AssistantManagementList(
                        assistants = assistants,
                        searchQuery = query.value,
                        selectedTagIds = selected.value,
                        onMove = { _, _ -> error("Unexpected reorder") },
                        modifier = Modifier.size(width.value, 640.dp),
                    ) { assistant, modifier ->
                        AssistantItem(
                            assistant = assistant,
                            tags = labels,
                            memoryCount = 12,
                            canDelete = assistants.size > 1,
                            onEdit = { edits += assistant.id },
                            onCopy = { copies += assistant.id },
                            onDelete = { deletions += assistant.id },
                            modifier = modifier.testTag(assistant.id.toString()),
                        )
                    }
                }
            }
        }
    }

    private fun item(assistant: Assistant) = compose.onNodeWithTag(assistant.id.toString())
    private fun bounds(assistant: Assistant) = item(assistant).fetchSemanticsNode().boundsInRoot
    private fun label(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test
    fun `adding a tag narrows results and removing it restores them`() {
        val other = Uuid.random()
        host(listOf(first, second.copy(tags = listOf(other)), third.copy(tags = listOf(tag, other))))
        compose.runOnIdle { selected.value = setOf(tag, other) }
        item(first).assertDoesNotExist()
        item(second).assertDoesNotExist()
        item(third).assertIsDisplayed()

        compose.runOnIdle { selected.value = setOf(other) }
        item(first).assertDoesNotExist()
        item(second).assertIsDisplayed()
        item(third).assertIsDisplayed()

        compose.runOnIdle { selected.value = emptySet() }
        item(first).assertIsDisplayed()
    }

    @Test
    fun `management stays a single full width column on both narrow and wide panes`() {
        host()
        assertEquals(328f, bounds(first).width, 0f)
        assertTrue(bounds(second).top > bounds(first).bottom)
        compose.runOnIdle { width.value = 456.dp }
        assertEquals(424f, bounds(first).width, 0f)
        assertTrue(bounds(second).top > bounds(first).bottom)
        assertTrue(bounds(third).top > bounds(second).bottom)
    }

    @Test
    fun `avatar and body edit the same assistant but the overflow menu does not`() {
        host(listOf(first))
        item(first).performTouchInput { click(Offset(36f, 36f)) }
        item(first).performTouchInput { click() }
        compose.onNodeWithContentDescription(label(R.string.more_options)).performTouchInput { click() }
        compose.onNodeWithText(label(R.string.assistant_page_delete)).assertIsNotEnabled()
        compose.onNodeWithText(label(R.string.assistant_page_clone)).performClick()
        compose.runOnIdle {
            assertEquals(listOf(first.id, first.id), edits)
            assertEquals(listOf(first.id), copies)
            assertTrue(deletions.isEmpty())
        }
    }

    @Test
    fun `query and tag filters intersect without disabling deletion of a nonfinal assistant`() {
        host()
        compose.runOnIdle { selected.value = setOf(tag) }
        item(second).assertDoesNotExist()
        item(first).assertIsDisplayed()
        item(third).assertIsDisplayed()
        compose.runOnIdle { query.value = "GAM" }
        item(first).assertDoesNotExist()
        item(third).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.more_options)).performClick()
        compose.onNodeWithText(label(R.string.assistant_page_delete)).performClick()
        compose.runOnIdle { assertEquals(listOf(third.id), deletions) }
    }

    @Test
    fun `long names and labels leave actions accessible at minimum width and large font`() {
        val name = "Assistant with a very long name".repeat(4)
        val labels = listOf("Long tag ".repeat(8), "Second", "Third", "Fourth")
        width.value = 312.dp
        host(listOf(first.copy(name = name, enableMemory = true)), labels, fontScale = 1.5f)
        compose.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(labels.first(), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("+2", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.more_options)).assertIsDisplayed()
    }

    @Test
    fun `filtered moves only refill visible slots using current assistant data`() {
        val edited = third.copy(name = "Edited")
        val fourth = Assistant(name = "Delta")
        val current = Settings(assistants = listOf(first, second, edited, fourth))
        val visible = setOf(first.id, third.id, fourth.id)
        val moved = current.moveAssistant(first.id, fourth.id, visible)
        assertEquals(listOf(edited, second, fourth, first), moved.assistants)
        assertEquals(current, moved.moveAssistant(first.id, third.id, visible))
        assertSame(current, current.moveAssistant(first.id, second.id, visible))
        val removed = current.copy(assistants = listOf(first, second, fourth))
        assertSame(removed, removed.moveAssistant(third.id, first.id, visible))
        assertSame(removed, removed.moveAssistant(first.id, third.id, visible))
        assertEquals(listOf(second, edited, first, fourth), current.moveAssistant(first.id, third.id).assistants)
    }

    @Test
    fun `moves insert in either direction and never overwrite an edit or revive a removed item`() {
        val edited = second.copy(name = "Edited during drag")
        val current = listOf(first, edited, third)
        val forward = current.moveById(first.id, third.id) { it.id }
        assertEquals(listOf(edited, third, first), forward)
        assertEquals(current, forward.moveById(first.id, second.id) { it.id })
        val removed = listOf(first, third)
        assertSame(removed, removed.moveById(first.id, second.id) { it.id })
        assertSame(removed, removed.moveById(second.id, first.id) { it.id })
        assertSame(current, current.moveById(first.id, first.id) { it.id })
    }
}

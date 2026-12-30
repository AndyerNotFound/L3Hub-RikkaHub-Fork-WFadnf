package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class HomeAssistantRailTest {
    @get:Rule
    val compose = createComposeRule()

    private val first = Assistant(name = "Alpha")
    private val second = Assistant(name = "Beta")
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun clickAndLongPressDispatchAssistantActions() {
        val clicks = mutableListOf<Uuid>()
        val longClicks = mutableListOf<Uuid>()
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    HomeAssistantRail(
                        assistants = listOf(first, second),
                        selectedAssistantId = first.id,
                        onClick = { clicks += it.id },
                        onLongClick = { longClicks += it.id },
                        modifier = Modifier.size(72.dp, 240.dp),
                    )
                }
            }
        }

        compose.onNodeWithContentDescription(first.name).assertIsSelected()
        compose.onNodeWithContentDescription(second.name).assertIsNotSelected().performClick()
        compose.onNodeWithContentDescription(first.name).performTouchInput { longClick() }

        compose.runOnIdle {
            assertEquals(listOf(second.id), clicks)
            assertEquals(listOf(first.id), longClicks)
        }
        compose.onNodeWithTag("homeAssistantIndicator").assertExists()
    }

    @Test
    fun indicatorAlignsWithSelectedAvatarBelowContentPadding() {
        var selected by mutableStateOf(first.id)
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    HomeAssistantRail(
                        assistants = listOf(first, second),
                        selectedAssistantId = selected,
                        onClick = { selected = it.id },
                        onLongClick = {},
                        modifier = Modifier.size(72.dp, 300.dp),
                        contentPadding = PaddingValues(top = 56.dp),
                    )
                }
            }
        }

        fun assertAligned(name: String) {
            val rowTop = compose.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot.top
            val indicatorTop = compose.onNodeWithTag("homeAssistantIndicator").fetchSemanticsNode().boundsInRoot.top
            // Row height 64dp, avatar 46dp -> avatar top is 9dp below the row top.
            assertEquals(rowTop + 9f, indicatorTop, 1f)
        }

        assertAligned(first.name)
        compose.onNodeWithContentDescription(second.name).performClick()
        assertAligned(second.name)
        compose.onNodeWithContentDescription(first.name).performClick()
        assertAligned(first.name)
    }

    @Test
    fun badgesMarkAllAssistantsRegardlessOfSelection() {
        var selectedId by mutableStateOf<Uuid?>(first.id)
        var statuses by mutableStateOf(
            mapOf(first.id to ChatStatus.Awaiting, second.id to ChatStatus.Editing)
        )
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    HomeAssistantRail(
                        assistants = listOf(first, second),
                        selectedAssistantId = selectedId,
                        onClick = {},
                        onLongClick = {},
                        statuses = statuses,
                        modifier = Modifier.size(72.dp, 240.dp),
                    )
                }
            }
        }

        val awaiting = context.getString(R.string.approval_notices)
        val editing = context.getString(R.string.editing)
        compose.onAllNodesWithContentDescription(awaiting).assertCountEquals(1)
        compose.onAllNodesWithContentDescription(editing).assertCountEquals(1)

        // Switching the selected tab must not move or hide the badges of the other assistants.
        compose.runOnIdle { selectedId = second.id }
        compose.onNodeWithContentDescription(second.name).assertIsSelected()
        compose.onAllNodesWithContentDescription(awaiting).assertCountEquals(1)
        compose.onAllNodesWithContentDescription(editing).assertCountEquals(1)

        // Done / Archived are idle presentations and stay hidden; active statuses remain per assistant.
        compose.runOnIdle {
            statuses = mapOf(first.id to ChatStatus.Done, second.id to ChatStatus.Archived)
        }
        compose.onAllNodesWithContentDescription(awaiting).assertCountEquals(0)
        compose.onAllNodesWithContentDescription(editing).assertCountEquals(0)
        compose.onAllNodesWithContentDescription(context.getString(R.string.floating_chat_status_done)).assertCountEquals(0)

        compose.runOnIdle { statuses = emptyMap() }
        compose.onAllNodesWithContentDescription(awaiting).assertCountEquals(0)
        compose.onAllNodesWithContentDescription(editing).assertCountEquals(0)
    }

    @Test
    fun latestConversationAssistantIsTheInitialSelectionWhenStillPresent() {
        val settings = Settings(assistants = listOf(first, second), assistantId = first.id)
        assertEquals(second.id, resolveHomeAssistantId(settings, second.id))
        assertEquals(first.id, resolveHomeAssistantId(settings, Uuid.random()))
    }

    @Test
    fun assistantsFollowConversationOrderAndKeepUnusedAssistantsAtTheEnd() {
        val third = Assistant(name = "Gamma")

        assertEquals(
            listOf(second, first, third),
            sortAssistantsByConversationOrder(listOf(first, second, third), listOf(second.id, first.id)),
        )
    }

    @Test
    fun tagSelectionAndAssistantSelectionAreCombined() {
        val tagId = Uuid.random()
        val tagged = first.copy(tags = listOf(tagId))
        val filter = HomeFilter(assistantId = tagged.id, assistantTagIds = setOf(tagId))

        assertEquals(setOf(tagged.id), assistantIdsMatchingFilter(listOf(tagged, second), filter))
        assertEquals(emptySet<Uuid>(), assistantIdsMatchingFilter(listOf(tagged, second), filter.copy(assistantTagIds = setOf(Uuid.random()))))
    }
}

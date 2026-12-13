package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.pages.assistant.moveAssistant
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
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
class HomeAssistantsTabTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = Tag(Uuid.random(), "Team")
    private val model = Model(modelId = "m", displayName = "Model A")
    private val first = Assistant(name = "Alpha", tags = listOf(tag.id), chatModelId = model.id)
    private val second = Assistant(name = "Beta")
    private val third = Assistant(name = "Gamma", tags = listOf(tag.id))
    private val settings = mutableStateOf(
        Settings(
            assistants = listOf(first, second, third),
            assistantTags = listOf(tag),
            providers = listOf(ProviderSetting.OpenAI(models = listOf(model))),
        )
    )
    private val chats = mutableListOf<Uuid>()
    private val edits = mutableListOf<Pair<Uuid, Boolean>>()

    private fun setCards(enabled: Boolean) {
        val current = settings.value
        settings.value = current.copy(displaySetting = current.displaySetting.copy(settingsCardLayout = enabled))
    }

    private fun host(fontScale: Float = 1f) {
        setCards(true)
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f, fontScale),
                    LocalAnimationsEnabled provides false,
                ) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        AssistantsTab(
                            settings = settings.value,
                            gridState = rememberLazyGridState(),
                            contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp),
                            onStartChat = { chats += it.id },
                            onEdit = { assistant, card -> edits += assistant.id to card },
                            onMove = { from, to, ids -> settings.value = settings.value.moveAssistant(from, to, ids) },
                        )
                    }
                }
            }
        }
    }

    private fun item(assistant: Assistant) = compose.onNodeWithText(assistant.name)
    private fun bounds(assistant: Assistant) = item(assistant).fetchSemanticsNode().boundsInRoot
    private fun edit(assistant: Assistant) = compose.onNodeWithContentDescription(
        RuntimeEnvironment.getApplication().getString(R.string.home_page_edit_assistant, assistant.name)
    )

    @Test
    fun `three compact columns have two start aligned lines below the controls`() {
        host()
        val card = bounds(first)
        assertEquals(104f, card.width, 0f)
        assertEquals(card.bottom, bounds(second).bottom, 0f)
        assertEquals(card.top, bounds(third).top, 0f)
        assertEquals(card.right + 8f, bounds(second).left, 0f)
        val title = compose.onNodeWithText(first.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val subtitle = compose.onNodeWithText(model.displayName, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(card.left + 8f, title.left, 0f)
        assertEquals(title.left, subtitle.left, 0f)
        assertTrue(subtitle.top >= title.bottom)
        assertTrue(subtitle.height > 0f && subtitle.bottom <= card.bottom)
        val button = edit(first).fetchSemanticsNode().boundsInRoot
        assertTrue(button.top >= card.top && button.right <= card.right)
        assertTrue(button.center.x > card.center.x && button.bottom <= title.top)
        edit(first).assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
    }

    @Test
    fun `larger fonts reduce columns and let text grow instead of clipping the card`() {
        host(fontScale = 1.5f)
        assertEquals(160f, bounds(first).width, 0f)
        assertTrue(bounds(first).height > 96f)
        assertTrue(bounds(third).top > bounds(second).bottom)
        edit(first).assertIsDisplayed()
    }

    @Test
    fun `body and avatar start chats while only the grid editor requests a shared transition`() {
        host()
        item(first).performTouchInput { click(Offset(28f, 28f)) }
        item(first).performTouchInput { click(Offset(28f, 66f)) }
        // 靠近 48dp 热区左边缘，在可见的编辑按钮之外。
        item(first).performTouchInput { click(Offset(55f, 28f)) }
        compose.runOnIdle { setCards(false) }
        assertEquals(328f, bounds(first).width, 0f)
        assertTrue(bounds(second).top > bounds(first).bottom)
        item(second).performTouchInput { click() }
        edit(second).performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(first.id, first.id, second.id), chats)
            assertEquals(listOf(first.id to true, second.id to false), edits)
        }
    }

    private fun drag(from: Assistant, to: Assistant) {
        val source = bounds(from)
        val distance = bounds(to).center - source.center
        val root = compose.onRoot()
        root.performTouchInput {
            down(source.topLeft + Offset(28f, 28f))
            moveBy(Offset.Zero, delayMillis = viewConfiguration.longPressTimeoutMillis + 100L)
        }
        // 分批派发，让长按先建立拖拽，再让列表在抬手前完成重排。
        root.performTouchInput { moveBy(distance) }
        root.performTouchInput { up() }
    }

    @Test
    fun `long press reorders filtered cards and rows without moving hidden assistants or opening chats`() {
        host()
        compose.onNodeWithText(tag.name).performClick()
        item(second).assertDoesNotExist()
        drag(first, third)
        compose.runOnIdle {
            assertEquals(listOf(third, second, first), settings.value.assistants)
            setCards(false)
        }
        item(second).assertDoesNotExist()
        drag(third, first)
        compose.onNodeWithText(tag.name).performClick()
        item(second).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(first, second, third), settings.value.assistants)
            assertTrue(chats.isEmpty() && edits.isEmpty())
        }
    }
}

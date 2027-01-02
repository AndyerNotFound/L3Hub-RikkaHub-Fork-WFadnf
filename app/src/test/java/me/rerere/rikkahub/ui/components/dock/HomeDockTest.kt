package me.rerere.rikkahub.ui.components.dock

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class HomeDockTest {
    @get:Rule val compose = createComposeRule()
    private val hidden = mutableStateOf(false)
    private val selected = mutableStateOf(0)
    private val clicks = mutableListOf<String>()

    private fun mount() {
        val state = DockState()
        val icon = HugeIcons.BubbleChat
        fun item(name: String) = DockAction(icon, name, Color.Blue) { clicks += name }
        val topActions = listOf(item("search"), item("new"), item("view"))
        val dock = HomeDockSpec(
            topActions = topActions,
            tabs = List(3) { i -> DockSideAction(icon, "tab$i", Color.Red) { selected.value = i } },
            position = { selected.value.toFloat() },
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        val action = if (selected.value == 1) "export" else "chat"
                        ProvideDock(icon, action, { clicks += action }, content = FloatingBarContent.HomeNavigation(dock),
                            wheel = listOf(topActions.first(), item("middle"), topActions.last()))
                        DockHost(state, hidden = hidden.value)
                    }
                }
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
        .fetchSemanticsNode().boundsInRoot

    @Test
    fun twoRowsCollapseToTheSameHeightAsTheCompactComposer() {
        mount()
        val body = bounds(DOCK_TAG)
        val primary = bounds("home_primary")
        val tab = bounds("home_tab_1")
        assertEquals(84f, body.height, 1f)
        assertEquals(36f, primary.height, 1f)
        assertEquals(36f, tab.height, 1f)
        assertEquals(4f, primary.top - body.top, 1f)
        assertEquals(4f, tab.top - primary.bottom, 1f)
        assertEquals(4f, body.bottom - tab.bottom, 1f)
        compose.runOnIdle { hidden.value = true }
        val collapsed = bounds(DOCK_TAG)
        assertEquals(44f, collapsed.height, 1f)
        assertEquals(body.bottom, collapsed.bottom, 1f)
        assertEquals(tab, bounds("home_tab_1"))
    }

    @Test
    fun pageActionsShareTheCompactInsetAndKeepBothTargets() {
        val state = DockState()
        fun item(name: String) = DockAction(HugeIcons.BubbleChat, name, Color.Blue) { clicks += name }
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        ProvidePageDock(primary = item("translate"), sides = listOf(item("language")))
                        DockHost(state)
                    }
                }
            }
        }
        val body = bounds(DOCK_TAG)
        val primary = bounds("page_primary")
        assertEquals(32f, body.left, 1f)
        assertEquals(44f, body.height, 1f)
        assertEquals(36f, primary.height, 1f)
        assertEquals(4f, body.right - primary.right, 1f)
        compose.onNodeWithContentDescription("language").performClick()
        compose.onNodeWithTag("page_primary").performClick()
        assertEquals(listOf("language", "translate"), clicks)
    }

    @Test
    fun shortcutsAndTabsStayInPlaceWhenPrimaryActionChangesOrCollapses() {
        mount()
        val before = List(3) { bounds("home_tab_$it") }
        compose.onNodeWithContentDescription("search").performClick()
        compose.onNodeWithTag("home_primary").performClick()
        compose.onNodeWithContentDescription("view").performClick()
        compose.onNodeWithTag("home_tab_1").performClick()
        compose.onNodeWithTag("home_tab_1").assertIsSelected()
        compose.onNodeWithTag("home_primary").performClick()
        compose.runOnIdle { hidden.value = true }
        compose.onNodeWithTag("home_primary").assertDoesNotExist()
        assertEquals(before, List(3) { bounds("home_tab_$it") })
        compose.onNodeWithTag("home_tab_2").performClick()
        compose.runOnIdle { hidden.value = false }
        compose.onNodeWithTag("home_primary").performClick()
        assertEquals(listOf("search", "chat", "view", "export", "chat"), clicks)
    }

    @Test
    fun wheelShrinksAroundPrimaryActionAndReleasesToSameDock() {
        mount()
        val body = bounds(DOCK_TAG)
        val primary = bounds("home_primary")
        val host = compose.onNodeWithTag(DOCK_TAG, useUnmergedTree = true)
        host.performTouchInput {
            val start = primary.center - body.topLeft
            down(start)
            moveTo(start, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
        }
        val circle = bounds(DOCK_TAG)
        assertEquals(72f, circle.width, 1f)
        assertEquals(circle.width, circle.height, 1f)
        assertEquals(primary.center.y, circle.center.y, 1f)
        host.performTouchInput { moveTo(center - Offset(0f, 132f)); up() }
        assertEquals(body, bounds(DOCK_TAG))
        assertEquals(listOf("middle"), clicks)
    }
}

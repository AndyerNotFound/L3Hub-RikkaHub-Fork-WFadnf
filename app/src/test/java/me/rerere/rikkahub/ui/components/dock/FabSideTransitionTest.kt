package me.rerere.rikkahub.ui.components.dock

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FabSideTransitionTest {
    @get:Rule val compose = createComposeRule()

    private val clicks = mutableListOf<String>()
    private val left = DockSideAction(HugeIcons.BubbleChat, "test", SpectrumColors.first()) { clicks += "test" }
    private val right = DockSideAction(HugeIcons.BubbleChat, "delete", SpectrumColors.last()) { clicks += "delete" }
    private val sides = mutableStateOf(listOf(left, right))

    private fun mount(motion: Boolean = true) {
        val state = DockState()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides motion) {
                    Box(Modifier.fillMaxSize()) {
                        ProvideDock(HugeIcons.BubbleChat, "main", {}, sides = sides.value)
                        DockHost(state)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun icons() = compose.onAllNodesWithTag("app_fab_side_icon", useUnmergedTree = true)
        .fetchSemanticsNodes()

    private fun frame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    @Test
    fun `one face rolls while the other stays and actions immediately follow the new content`() {
        mount()
        val stable = compose.onNodeWithContentDescription("delete").fetchSemanticsNode()
        val button = compose.onNodeWithContentDescription("test").fetchSemanticsNode().boundsInRoot
        assertEquals(2, icons().size)
        compose.mainClock.autoAdvance = false
        val add = left.copy(icon = HugeIcons.MessageAdd01, label = "add", onClick = { clicks += "add" })
        compose.runOnIdle { sides.value = listOf(add, right) }
        repeat(5) { frame() }
        assertEquals(3, icons().size)
        compose.onNodeWithContentDescription("test").assertDoesNotExist()
        val current = compose.onNodeWithContentDescription("add")
        assertEquals(button, current.fetchSemanticsNode().boundsInRoot)
        assertEquals(stable.id, compose.onNodeWithContentDescription("delete").fetchSemanticsNode().id)
        current.performClick()
        repeat(16) { frame() }
        assertEquals(2, icons().size)
        compose.runOnIdle { sides.value = listOf(add.copy(onClick = { clicks += "updated" }), right) }
        repeat(5) { frame() }
        assertEquals(2, icons().size)
        current.performClick()
        compose.runOnIdle { assertEquals(listOf("add", "updated"), clicks) }
    }

    @Test
    fun `outer slots can reverse mid flight without replacing or moving the inner pair`() {
        mount()
        val pair = sides.value
        val four = listOf(left.copy(label = "outer start"), left, right, right.copy(label = "outer end"))
        val inner = compose.onNodeWithContentDescription("test")
        val initial = inner.fetchSemanticsNode()
        val bounds = initial.boundsInRoot
        fun dotX() = compose.onNodeWithTag("app_fab_highlight").fetchSemanticsNode().boundsInRoot.center.x
        val x = dotX()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { sides.value = four }
        repeat(5) { frame() }
        assertEquals(4, icons().size)
        val middle = dotX()
        repeat(15) { frame() }
        val end = dotX()
        assertTrue(middle > minOf(x, end) && middle < maxOf(x, end))
        assertEquals(bounds, inner.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { sides.value = pair }
        repeat(5) { frame() }
        compose.onNodeWithContentDescription("outer start").assertDoesNotExist()
        compose.onNodeWithContentDescription("outer end").assertDoesNotExist()
        compose.runOnIdle { sides.value = four }
        repeat(20) { frame() }
        assertEquals(4, icons().size)
        assertEquals(initial.id, inner.fetchSemanticsNode().id)
        assertEquals(bounds, inner.fetchSemanticsNode().boundsInRoot)
        assertEquals(end, dotX(), 1f)
    }

    @Test
    fun `disabled motion and label only changes leave a single actionable target per slot`() {
        mount(motion = false)
        compose.runOnIdle { sides.value = listOf(left, right.copy(label = "cancel", onClick = { clicks += "cancel" })) }
        compose.onNodeWithContentDescription("delete").assertDoesNotExist()
        compose.onNodeWithContentDescription("cancel").performClick()
        assertEquals(2, icons().size)
        compose.runOnIdle { assertEquals(listOf("cancel"), clicks) }
    }
}

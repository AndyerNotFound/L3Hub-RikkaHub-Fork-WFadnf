package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.MutableWindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.ui.components.dock.DOCK_TAG
import me.rerere.rikkahub.ui.components.dock.DockHost
import me.rerere.rikkahub.ui.components.dock.DockActionSpec
import me.rerere.rikkahub.ui.components.dock.DockState
import me.rerere.rikkahub.ui.components.dock.DockAnchor
import me.rerere.rikkahub.ui.components.dock.DockComposer
import me.rerere.rikkahub.ui.components.dock.LocalDock
import me.rerere.rikkahub.ui.components.dock.FloatingBarContent
import me.rerere.rikkahub.ui.components.dock.PublishFloatingBar
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalLayoutApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class ComposerMenuTransitionTest {
    @get:Rule val compose = createComposeRule()
    private val overlay = ComposerOverlayState()
    private val ime = MutableWindowInsets()
    private val open = mutableStateOf(false)
    private var selections = 0

    private fun mount(
        right: Boolean,
        animated: Boolean = true,
        withField: Boolean = false,
        content: @Composable (afterClose: (() -> Unit) -> Unit) -> Unit = { afterClose ->
            Box(Modifier.testTag("item").fillMaxWidth().height(120.dp)
                .clickable { afterClose { selections++ } })
        },
    ) {
        val settings = Settings()
        val state = DockState()
        val anchor = DockAnchor(compose.density, ime)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalDock provides state, LocalComposerOverlay provides overlay,
                    LocalAnimationsEnabled provides animated, LocalSettings provides settings,
                ) {
                    Box(Modifier.fillMaxSize().padding(start = 12.dp, top = 24.dp, end = 12.dp)) {
                        Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(ime)) {
                            Spacer(Modifier.fillMaxWidth().then(anchor.slot()))
                        }
                        PublishFloatingBar(
                            DockActionSpec(HugeIcons.BubbleChat, "write", {}),
                            FloatingBarContent.ChatEditor(anchor,
                            DockComposer(
                                expanded = true, fullscreen = 0f, editorColor = Color.White,
                                opaqueColor = Color.White, ring = false, microphone = false,
                                noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                decoration = { Modifier }, water = { Modifier },
                                editor = { _, _ ->
                                    Box(
                                        Modifier.fillMaxWidth().height(120.dp).padding(12.dp),
                                        contentAlignment = if (right) Alignment.BottomEnd else Alignment.BottomStart,
                                    ) {
                                        if (withField) {
                                            BasicTextField(
                                                value = "", onValueChange = {},
                                                modifier = Modifier.align(Alignment.TopCenter)
                                                    .testTag("field").size(180.dp, 36.dp),
                                            )
                                        }
                                        ComposerMenu(open.value, onDismiss = { open.value = false }, button = {
                                            Box(Modifier.testTag("source").size(if (right) 30.dp else 45.dp)
                                                .clickable { open.value = true })
                                        }, content = content)
                                    }
                                },
                                overlay = { overlay.panel?.let { key(it) { ComposerMenuLayer(it, hazeState = null) } } },
                                ),
                            ),
                        )
                        DockHost(state)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun bounds(tag: String): Rect = node(tag).fetchSemanticsNode().boundsInWindow

    private fun frame(lift: Int): Rect? {
        compose.runOnIdle { ime.insets = WindowInsets(bottom = lift) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        val shell = compose.onAllNodesWithTag("composer_menu_surface", useUnmergedTree = true)
            .fetchSemanticsNodes().singleOrNull()?.boundsInWindow ?: return null
        val source = bounds("source")
        val editor = bounds(DOCK_TAG)
        val t = (shell.width - source.width) / (300f - source.width)
        assertTrue("shell=$shell source=$source", t in 0f..1f)
        if (source.center.x < editor.center.x) {
            assertEquals(source.left, shell.left, 1f)
        } else {
            assertEquals(source.right, shell.right, 1f)
        }
        assertEquals(source.bottom, shell.bottom, 1f)
        assertEquals(source.height + (120f - source.height) * t, shell.height, 1.5f)
        // The actual transformed item, not just its pre-transform measured size, stays full size.
        val item = node("item").fetchSemanticsNode().layoutInfo.coordinates.boundsInWindow(clipBounds = false)
        assertEquals(300f, item.width, 0.5f)
        assertEquals(120f, item.height, 0.5f)
        return shell
    }

    @Test
    fun openingAndOutsideDismissPreserveBothFocusStatesAndDockBounds() {
        mount(right = false, withField = true)
        for (focused in listOf(false, true)) {
            if (focused) node("field").performTouchInput { click() }
            fun checkFocus() {
                if (focused) node("field").assertIsFocused() else node("field").assertIsNotFocused()
            }
            checkFocus()
            val before = bounds(DOCK_TAG)
            node("source").performTouchInput { click() }
            node("composer_menu_surface").assertExists()
            checkFocus()
            assertEquals(before, bounds(DOCK_TAG))
            compose.onRoot().performTouchInput { click(center) }
            compose.waitForIdle()
            assertNull(overlay.panel)
            assertEquals(0, selections)
            checkFocus()
            assertEquals(before, bounds(DOCK_TAG))
        }
    }

    @Test
    fun actionRowsFillTheMenuWithoutGapsInsideOrBetweenGroups() {
        val messages = listOf(QuickMessage(title = "First", content = "A"), QuickMessage(title = "Second", content = "B"))
        mount(right = false, animated = false) { afterClose ->
            PresetMenuGroup(messages, onClick = { afterClose { selections++ } })
            ActionMenuItem(label = "Delete", destructive = true) { afterClose { selections++ } }
        }
        node("source").performClick()
        val menu = bounds("composer_menu_surface")
        var nextTop = menu.top
        for (label in listOf("First", "Second", "Delete")) {
            val row = compose.onNodeWithText(label).assertHasClickAction().fetchSemanticsNode().boundsInWindow
            assertEquals(menu.left, row.left, 0.5f)
            assertEquals(menu.right, row.right, 0.5f)
            assertEquals(nextTop, row.top, 0.5f)
            assertTrue(row.height >= 48f)
            nextTop = row.bottom
        }
        assertEquals(menu.bottom, nextTop, 0.5f)
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertNull(overlay.panel)
        assertEquals(1, selections)
    }

    @Test
    fun leftButtonGrowsAndRetractsWithTheKeyboardWithoutStretchingItems() {
        mount(right = false)
        compose.mainClock.autoAdvance = false
        node("source").performClick()
        val opening = List(24) { frame(it * 6) }.filterNotNull()
        assertEquals(45f, opening.first().width, 2f)
        assertEquals(300f, opening.last().width, 0f)
        node("item").performClick()
        assertEquals(0, selections)
        val closing = List(24) { frame((23 - it) * 6) }.filterNotNull()
        for (frames in listOf(opening, closing.asReversed())) {
            assertTrue(frames.any { it.width in 60f..280f })
            assertTrue(frames.zipWithNext().all { (a, b) -> a.width <= b.width })
        }
        assertEquals(45f, closing.last().width, 2f)
        assertNull(overlay.panel)
        assertEquals(1, selections)
    }

    @Test
    fun rightButtonReversesFromTheCurrentFrameAndReopens() {
        mount(right = true)
        compose.mainClock.autoAdvance = false
        node("source").performClick()
        val opening = List(9) { frame(0) }.filterNotNull()
        assertEquals(30f, opening.first().width, 2f)
        val middle = opening.last().width
        assertTrue(middle in 40f..290f)
        compose.runOnIdle { open.value = false }
        val closing = List(4) { requireNotNull(frame(0)) }
        assertTrue(closing.last().width > 30f && closing.last().width < middle)
        compose.runOnIdle { open.value = true }
        val reopening = List(24) { requireNotNull(frame(0)) }
        assertTrue(reopening.first().width in 30f..middle)
        assertEquals(300f, reopening.last().width, 0f)
        compose.runOnIdle { open.value = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertNull(overlay.panel)
    }

    @Test
    fun disabledMotionAndLongMenuStillFitAboveTheButtonBottom() {
        mount(right = true, animated = false)
        val lift = bounds("source").bottom.toInt() - 110
        compose.runOnIdle { ime.insets = WindowInsets(bottom = lift) }
        node("source").performClick()
        val menu = bounds("composer_menu_surface")
        assertEquals(300f, menu.width, 0f)
        assertEquals(bounds("source").bottom, menu.bottom, 1f)
        assertTrue(menu.top >= 8f && menu.height in 80f..110f)
        node("item").performClick()
        compose.waitForIdle()
        assertNull(overlay.panel)
        assertEquals(1, selections)
    }
}

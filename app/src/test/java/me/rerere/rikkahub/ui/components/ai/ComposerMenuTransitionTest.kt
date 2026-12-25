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
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.rikkahub.ui.components.fab.APP_FAB_TAG
import me.rerere.rikkahub.ui.components.fab.AppFabHost
import me.rerere.rikkahub.ui.components.fab.AppFabSpec
import me.rerere.rikkahub.ui.components.fab.AppFabState
import me.rerere.rikkahub.ui.components.fab.FabAnchor
import me.rerere.rikkahub.ui.components.fab.FabComposer
import me.rerere.rikkahub.ui.components.fab.LocalAppFab
import me.rerere.rikkahub.ui.components.fab.FloatingBarContent
import me.rerere.rikkahub.ui.components.fab.PublishFloatingBar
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
    private val surface = ComposerSurfaceBounds()
    private val ime = MutableWindowInsets()
    private val open = mutableStateOf(false)
    private var selections = 0

    private fun mount(right: Boolean, animated: Boolean = true) {
        val state = AppFabState()
        val anchor = FabAnchor(compose.density, ime)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalAppFab provides state, LocalComposerOverlay provides overlay,
                    LocalAnimationsEnabled provides animated,
                ) {
                    Box(Modifier.fillMaxSize().padding(start = 12.dp, top = 24.dp, end = 12.dp)) {
                        Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(ime)) {
                            Spacer(Modifier.fillMaxWidth().then(anchor.slot()))
                        }
                        PublishFloatingBar(
                            AppFabSpec(HugeIcons.BubbleChat, "write", {}),
                            FloatingBarContent.ChatEditor(anchor,
                            FabComposer(
                                expanded = true, fullscreen = 0f, editorColor = Color.White,
                                opaqueColor = Color.White, ring = false, microphone = false,
                                noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                onBounds = { surface.rect = it }, decoration = { Modifier }, water = { Modifier },
                                editor = { _, _ ->
                                    Box(
                                        Modifier.fillMaxWidth().height(120.dp).padding(12.dp),
                                        contentAlignment = if (right) Alignment.BottomEnd else Alignment.BottomStart,
                                    ) {
                                        ComposerMenu(open.value, onDismiss = { open.value = false }, button = {
                                            Box(Modifier.testTag("source").size(if (right) 30.dp else 45.dp)
                                                .clickable { open.value = true })
                                        }) { afterClose ->
                                            Box(Modifier.testTag("item").fillMaxWidth().height(120.dp)
                                                .clickable { afterClose { selections++ } })
                                        }
                                    }
                                },
                                overlay = { overlay.panel?.let { key(it) { ComposerMenuLayer(it, surface) } } },
                                ),
                            ),
                        )
                        AppFabHost(state)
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
        val editor = bounds(APP_FAB_TAG)
        val t = (shell.width - source.width) / (300f - source.width)
        assertTrue("shell=$shell source=$source", t in 0f..1f)
        assertEquals(source.center.x + (editor.center.x - source.center.x) * t, shell.center.x, 1.5f)
        assertEquals(source.bottom + (editor.top - source.bottom) * t, shell.bottom, 1.5f)
        assertEquals(source.height + (152f - source.height) * t, shell.height, 1.5f)
        // The actual transformed item, not just its pre-transform measured size, stays full size.
        val item = node("item").fetchSemanticsNode().layoutInfo.coordinates.boundsInWindow(clipBounds = false)
        assertEquals(268f, item.width, 0.5f)
        assertEquals(120f, item.height, 0.5f)
        return shell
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
    fun disabledMotionAndLongMenuStillFitAboveTheEditor() {
        mount(right = true, animated = false)
        val lift = bounds(APP_FAB_TAG).top.toInt() - 140
        compose.runOnIdle { ime.insets = WindowInsets(bottom = lift) }
        node("source").performClick()
        val menu = bounds("composer_menu_surface")
        assertEquals(300f, menu.width, 0f)
        assertEquals(bounds(APP_FAB_TAG).top, menu.bottom, 1f)
        assertTrue(menu.top >= 8f && menu.height in 80f..140f)
        node("item").performClick()
        compose.waitForIdle()
        assertNull(overlay.panel)
        assertEquals(1, selections)
    }
}

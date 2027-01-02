package me.rerere.rikkahub.ui.components.dock

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.MutableWindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DockIdentityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `extended button traverses intermediate widths without moving its center`() {
        val state = DockState()
        val extended = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        ProvideDock(HugeIcons.BubbleChat, "New conversation", {}, expanded = extended.value)
                        DockHost(state)
                    }
                }
            }
        }
        fun bounds() = compose.onNodeWithTag(DOCK_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val small = bounds()
        compose.mainClock.autoAdvance = false
        // A state change is published to the host before its animation starts. Sample both
        // transitions frame by frame so the check does not depend on that hand-off frame.
        fun transitionTo(target: Boolean): List<Rect> {
            compose.runOnIdle { extended.value = target }
            return List(24) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                bounds()
            }
        }
        val growing = transitionTo(true)
        val wide = growing.last()
        val shrinking = transitionTo(false)
        val collapsed = shrinking.last()
        assertTrue("FAB did not expand: $small -> $wide", wide.width > small.width)
        for (frames in listOf(growing, shrinking)) {
            assertTrue(
                "Expected an intermediate FAB width: ${frames.map { it.width }}",
                frames.any { it.width > small.width && it.width < wide.width },
            )
        }
        for (frame in growing + shrinking) {
            assertEquals(small.center.x, frame.center.x, 1f)
            assertEquals(small.center.y, frame.center.y, 1f)
            assertEquals(small.height, frame.height, 1f)
        }
        assertEquals(small.width, collapsed.width, 1f)
    }

    private fun setChatContent(
        expanded: State<Boolean>,
        anchor: DockAnchor = DockAnchor(),
        pageInsets: Modifier = Modifier,
        editorHeight: () -> Dp = { 192.dp },
        compactWheel: List<DockAction> = emptyList(),
        pageMotion: Modifier = Modifier,
    ) {
        val state = DockState()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.align(Alignment.BottomCenter)
                                .then(pageMotion)
                                .then(anchor.pane())
                                .then(pageInsets),
                        ) {
                            Spacer(Modifier.fillMaxWidth().testTag("chat-slot").then(anchor.slot()))
                        }
                        PublishFloatingBar(
                            DockActionSpec(HugeIcons.BubbleChat, "write", {}, wheel = compactWheel),
                            FloatingBarContent.ChatEditor(anchor,
                            DockComposer(
                                expanded = expanded.value, fullscreen = 0f, editorColor = Color.White,
                                opaqueColor = Color.White, ring = false, microphone = false,
                                noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                decoration = { Modifier }, water = { Modifier },
                                compact = compactWheel.isNotEmpty() && !expanded.value,
                                editor = { _, hit ->
                                    Spacer(Modifier.testTag("draft").fillMaxWidth().height(editorHeight()).then(hit))
                                },
                                ),
                            ),
                        )
                        DockHost(state)
                    }
                }
            }
        }
    }

    private fun chatBounds(tag: String = DOCK_TAG) =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun nextChatFrame(): Rect {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        return chatBounds()
    }

    @Test
    @Config(qualifiers = "w480dp-h960dp-mdpi")
    fun `holding the compact field changes only the shell and preserves the original pointer`() {
        val picks = mutableListOf<Int>()
        setChatContent(
            mutableStateOf(false), pageInsets = Modifier.windowInsetsPadding(WindowInsets(bottom = 8.dp)),
            editorHeight = { 64.dp }, compactWheel = List(7) { index ->
                DockAction(HugeIcons.BubbleChat, "choice$index", Color.Blue) { picks += index }
            },
        )
        val field = compose.onNodeWithTag("draft", useUnmergedTree = true)
        val id = field.fetchSemanticsNode().id
        val initial = chatBounds()
        val slot = chatBounds("chat-slot")
        assertTrue(initial.width > initial.height)
        fun hold(dx: Float) {
            field.performTouchInput {
                val point = center.copy(x = center.x + dx)
                down(point)
                moveTo(point, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            }
            compose.waitForIdle()
            val circle = chatBounds()
            assertEquals(72f, circle.width, 1f)
            assertEquals(circle.width, circle.height, 1f)
            assertEquals(initial.center.y, circle.center.y, 1f)
            assertEquals(slot, chatBounds("chat-slot"))
            assertEquals(id, field.fetchSemanticsNode().id)
        }
        hold(90f)
        field.performTouchInput { up() }
        assertEquals(initial, chatBounds())
        assertTrue(picks.isEmpty())
        hold(0f)
        field.performTouchInput { moveTo(center.copy(y = center.y - 132f)); up() }
        assertEquals(initial, chatBounds())
        assertEquals(listOf(3), picks)
        assertEquals(id, field.fetchSemanticsNode().id)
    }

    @Test
    fun `page translation and scale move the slot but not the dock`() {
        val progress = mutableStateOf(0f)
        setChatContent(
            expanded = mutableStateOf(true),
            pageInsets = Modifier.padding(32.dp),
            pageMotion = Modifier.graphicsLayer {
                translationX = size.width * progress.value / 2f
                translationY = -size.height * progress.value / 4f
                scaleX = 1f - progress.value * 0.3f
                scaleY = scaleX
            },
        )
        val dock = chatBounds()
        val slot = chatBounds("chat-slot")
        for (step in listOf(0.5f, 1f, 0.25f)) {
            compose.runOnIdle { progress.value = step }
            assertTrue(chatBounds("chat-slot") != slot)
            assertEquals(dock, chatBounds())
        }
    }

    @Test
    fun `page dock slides past the bottom gap at full width in both directions`() {
        val state = DockState()
        val visible = mutableStateOf(true)
        val action = DockAction(HugeIcons.BubbleChat, "translate") {}
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        ProvidePageDock(primary = action, visible = visible.value)
                        DockHost(state)
                    }
                }
            }
        }
        val body = compose.onNodeWithTag(DOCK_TAG, useUnmergedTree = true)
        val initial = body.getUnclippedBoundsInRoot()
        val bottom = compose.onRoot().getUnclippedBoundsInRoot().bottom
        compose.mainClock.autoAdvance = false
        fun frames(show: Boolean) = run {
            compose.runOnIdle { visible.value = show }
            List(24) {
                compose.mainClock.advanceTimeByFrame()
                body.getUnclippedBoundsInRoot()
            }
        }
        val exit = frames(false)
        val enter = frames(true)
        assertEquals(bottom, exit.last().top)
        assertEquals(initial, enter.last())
        for (steps in listOf(exit, enter.asReversed())) {
            assertTrue(steps.any { it.top > initial.top && it.top < bottom })
            assertTrue(steps.all { it.left == initial.left && it.right == initial.right })
            assertTrue(steps.zipWithNext().all { (a, b) -> a.top <= b.top })
        }
    }

    @Test
    fun `chat editor morphs from a square without flashing full width or overshooting the bottom`() {
        val expanded = mutableStateOf(false)
        setChatContent(expanded)
        val start = chatBounds()
        assertEquals(start.height, start.width, 1f)
        compose.mainClock.autoAdvance = false
        fun frames(open: Boolean): List<Rect> {
            compose.runOnIdle { expanded.value = open }
            return List(26) { nextChatFrame() }
        }
        val opening = frames(true)
        val end = opening.last()
        val closing = frames(false)
        assertTrue(end.width > start.width && end.height > start.height)
        assertEquals(start, closing.last())
        for (samples in listOf(opening, closing.asReversed())) {
            assertTrue(samples.any { it.width > start.width && it.width < end.width })
            for ((a, b) in samples.zipWithNext()) {
                assertTrue("width reversed: $a -> $b", b.width >= a.width)
                assertTrue("height reversed: $a -> $b", b.height >= a.height)
            }
            for (frame in samples) {
                val t = (frame.width - start.width) / (end.width - start.width)
                assertEquals(start.bottom + (end.bottom - start.bottom) * t, frame.bottom, 2f)
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Config(qualifiers = "w480dp-h960dp-mdpi")
    @Test
    fun `chat follows the full net IME lift even when the button finishes closing first`() {
        val ime = MutableWindowInsets()
        val nav = WindowInsets(bottom = 24)
        val expanded = mutableStateOf(false)
        setChatContent(
            expanded, DockAnchor(compose.density, ime.exclude(nav)),
            Modifier.windowInsetsPadding(ime).windowInsetsPadding(nav),
        )
        val start = chatBounds()
        val dock = chatBounds("chat-slot")
        compose.mainClock.autoAdvance = false
        fun frame(imeBottom: Int): Rect {
            compose.runOnIdle { ime.insets = WindowInsets(bottom = imeBottom) }
            val body = nextChatFrame()
            val t = (body.width - start.width) / (dock.width - start.width)
            val lift = (imeBottom - 24).coerceAtLeast(0)
            val expected = start.bottom + (dock.bottom - start.bottom) * t - lift
            assertEquals("ime=$imeBottom t=$t body=$body", expected, body.bottom, 2f)
            return body
        }
        compose.runOnIdle { expanded.value = true }
        val opening = List(26) { frame((it * 16).coerceAtMost(168)) }
        assertTrue(opening.any { it.width > start.width && it.width < dock.width })
        assertEquals(dock.width, opening.last().width, 1f)
        compose.runOnIdle { expanded.value = false }
        val closing = List(29) { frame(168 - it * 6) }
        assertTrue(closing.any { it.width > start.width && it.width < dock.width })
        assertTrue(closing.any { it.width == start.width && it.bottom < start.bottom - 2f })
        assertEquals(start, closing.last())

        // A new keyboard session on the same page belongs to another field, not the folded FAB.
        compose.runOnIdle { ime.insets = WindowInsets(bottom = 168) }
        repeat(3) { assertEquals(start, nextChatFrame()) }
    }

    @Config(qualifiers = "w480dp-h960dp-mdpi")
    @Test
    fun `line changes and clearing a draft move only the top even during a reversed morph`() {
        val expanded = mutableStateOf(false)
        val height = mutableStateOf(96.dp)
        setChatContent(expanded, editorHeight = { height.value })
        val start = chatBounds()
        val dock = chatBounds("chat-slot")
        val draft = compose.onNodeWithTag("draft", useUnmergedTree = true)
        compose.mainClock.autoAdvance = false
        fun frame(): Rect {
            val body = nextChatFrame()
            val t = (body.width - start.width) / (dock.width - start.width)
            assertEquals("t=$t body=$body", start.bottom + (dock.bottom - start.bottom) * t, body.bottom, 2f)
            if (t > 0f) {
                // The un-clipped draft is measured at full width, even mid-morph.
                val measured = draft.fetchSemanticsNode().size.height
                assertEquals("draft=$measured t=$t body=$body", start.height + (measured - start.height) * t, body.height, 2f)
            }
            return body
        }
        fun resize(dp: Int): List<Rect> {
            compose.runOnIdle { height.value = dp.dp }
            // Check every frame, including the hand-off to the host and the first new measurement.
            val frames = List(3) { frame() }
            assertEquals(with(compose.density) { dp.dp.roundToPx() }, draft.fetchSemanticsNode().size.height)
            return frames
        }
        compose.runOnIdle { expanded.value = true }
        repeat(26) { frame() }
        for (dp in listOf(120, 144, 192, 168, 96)) {
            val body = resize(dp).last()
            assertEquals(dock.width, body.width, 1f)
            assertEquals(with(compose.density) { dp.dp.toPx() }, body.height, 1f)
        }
        compose.runOnIdle { expanded.value = false }
        val closing = resize(192) + resize(96) + resize(192)
        assertTrue(closing.last().width > start.width && closing.last().width < dock.width)
        compose.runOnIdle { expanded.value = true }
        val reopening = resize(96) + resize(192) + resize(96) + List(17) { frame() }
        assertTrue(reopening.any { it.width > start.width && it.width < dock.width })
        assertEquals(dock.width, reopening.last().width, 1f)
    }

    @Test
    fun `two wings flank the center and hiding the group keeps its claim`() {
        val state = DockState()
        val visible = mutableStateOf(true)
        val clicks = mutableListOf<String>()
        val icon = HugeIcons.BubbleChat
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        ProvideDock(
                            icon, "save", { clicks += "save" },
                            sides = listOf(
                                DockSideAction(icon, "test", SpectrumColors.first()) { clicks += "test" },
                                DockSideAction(icon, "delete", SpectrumColors.last()) { clicks += "delete" },
                            ),
                            visible = visible.value,
                        )
                        DockHost(state)
                    }
                }
            }
        }
        val left = compose.onNodeWithContentDescription("test")
        val right = compose.onNodeWithContentDescription("delete")
        val save = compose.onNode(hasContentDescription("save") and hasClickAction())
        val centerX = save.fetchSemanticsNode().boundsInRoot.center.x
        val leftX = left.fetchSemanticsNode().boundsInRoot.center.x
        val rightX = right.fetchSemanticsNode().boundsInRoot.center.x
        assertTrue(leftX < centerX && centerX < rightX)
        assertEquals(centerX - leftX, rightX - centerX, 2f)
        left.performClick()
        save.performClick()
        right.performClick()
        val owner = compose.runOnIdle { state.active!!.owner }
        compose.runOnIdle { visible.value = false }
        listOf(left, save, right).forEach { it.assertDoesNotExist() }
        compose.runOnIdle {
            assertSame(owner, state.active?.owner)
            assertEquals("save", state.current?.label)
            visible.value = true
        }
        save.performClick()
        compose.runOnIdle { assertEquals(listOf("test", "save", "delete", "save"), clicks) }
    }

    @Test
    fun `one body survives scroll, route gaps, wheel and editor changes`() {
        val route = mutableStateOf("home")
        val hidden = mutableStateOf(false)
        val expanded = mutableStateOf(false)
        val state = DockState { route.value }
        val anchor = DockAnchor()
        val clicks = mutableListOf<String>()
        val icon = HugeIcons.BubbleChat
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalFabRoute provides "home") {
                            ProvideDock(
                                HugeIcons.MessageAdd01, "new", { clicks += "home" },
                                sides = List(4) { DockSideAction(icon, "side$it", Color.Blue) {} },
                                wheel = listOf(DockAction(icon, "wheel", Color.Red) {}),
                            )
                        }
                        if (route.value == "chat") {
                            CompositionLocalProvider(LocalFabRoute provides "chat") {
                                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(anchor.slot()))
                                PublishFloatingBar(
                                    DockActionSpec(icon, "write", { clicks += "chat" }),
                                    FloatingBarContent.ChatEditor(anchor,
                                    DockComposer(
                                        expanded = expanded.value, fullscreen = 0f, editorColor = Color.White,
                                        opaqueColor = Color.White, ring = false, microphone = false,
                                        noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                        decoration = { Modifier }, water = { Modifier },
                                        editor = { _, _ -> Spacer(Modifier.height(96.dp).testTag("editor")) },
                                        ),
                                    ),
                                )
                            }
                        }
                        DockHost(state, hidden = hidden.value)
                    }
                }
            }
        }
        fun bodyId() = compose.onNodeWithTag(DOCK_TAG, useUnmergedTree = true).fetchSemanticsNode().id
        val id = bodyId()
        compose.onNodeWithContentDescription("new").performClick()
        compose.runOnIdle { hidden.value = true }
        assertEquals(id, bodyId())
        compose.runOnIdle { route.value = "none" }
        assertEquals(id, bodyId())
        compose.runOnIdle { route.value = "chat" }
        assertEquals(id, bodyId())
        compose.onNodeWithContentDescription("write").performClick()
        compose.runOnIdle { expanded.value = true }
        compose.onNodeWithTag("editor").assertExists()
        assertEquals(id, bodyId())
        compose.runOnIdle { hidden.value = false; route.value = "home" }
        assertEquals(id, bodyId())
        compose.onNodeWithContentDescription("new").performClick()
        compose.runOnIdle { assertEquals(listOf("home", "chat", "home"), clicks) }
    }

    @Test
    fun `home dock stays visible while the incoming chat anchor is waiting for layout`() {
        val route = mutableStateOf("home")
        val chatSlotReady = mutableStateOf(false)
        val state = DockState { route.value }
        val anchor = DockAnchor()
        val icon = HugeIcons.BubbleChat
        val homeDock = HomeDockSpec(
            topActions = listOf(
                DockAction(icon, "search", Color.Blue) {},
                DockAction(icon, "new", Color.Blue) {},
                DockAction(icon, "view", Color.Blue) {},
            ),
            tabs = listOf(
                DockSideAction(icon, "conversations", Color.Blue) {},
                DockSideAction(icon, "stats", Color.Blue) {},
                DockSideAction(icon, "profile", Color.Blue) {},
            ),
            position = { 0f },
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDock provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        if (route.value == "home") {
                            CompositionLocalProvider(LocalFabRoute provides "home") {
                                ProvideDock(
                                    icon = HugeIcons.MessageAdd01,
                                    label = "new",
                                    onClick = {},
                                    content = FloatingBarContent.HomeNavigation(homeDock),
                                )
                            }
                        }
                        if (route.value == "chat") {
                            CompositionLocalProvider(LocalFabRoute provides "chat") {
                                if (chatSlotReady.value) {
                                    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(anchor.slot()))
                                }
                                PublishFloatingBar(
                                    DockActionSpec(icon, "write", {}),
                                    FloatingBarContent.ChatEditor(anchor,
                                    DockComposer(
                                        expanded = false, fullscreen = 0f, editorColor = Color.White,
                                        opaqueColor = Color.White, ring = false, microphone = false,
                                        noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                        decoration = { Modifier }, water = { Modifier },
                                        compact = true,
                                        editor = { _, _ -> Spacer(Modifier.height(64.dp).testTag("editor")) },
                                        ),
                                    ),
                                )
                            }
                        }
                        DockHost(state)
                    }
                }
            }
        }
        fun bodyBounds() = compose.onNodeWithTag(DOCK_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        val homeBounds = bodyBounds()
        assertTrue(homeBounds.width > homeBounds.height * 2)
        compose.runOnIdle { route.value = "chat" }
        compose.waitForIdle()
        val bridgeBounds = bodyBounds()
        assertTrue("home dock collapsed to a FAB during anchor hand-off: $bridgeBounds", bridgeBounds.width > bridgeBounds.height * 2)

        compose.runOnIdle { chatSlotReady.value = true }
        repeat(8) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        val chatBounds = bodyBounds()
        assertTrue(chatBounds.width > chatBounds.height)
    }
}

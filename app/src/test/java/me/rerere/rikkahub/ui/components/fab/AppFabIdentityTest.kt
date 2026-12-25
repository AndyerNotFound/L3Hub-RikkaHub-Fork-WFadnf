package me.rerere.rikkahub.ui.components.fab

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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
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
class AppFabIdentityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `extended button traverses intermediate widths without moving its center`() {
        val state = AppFabState()
        val extended = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppFab provides state, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        ProvideAppFab(HugeIcons.BubbleChat, "New conversation", {}, expanded = extended.value)
                        AppFabHost(state)
                    }
                }
            }
        }
        fun bounds() = compose.onNodeWithTag(APP_FAB_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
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
        anchor: FabAnchor = FabAnchor(),
        pageInsets: Modifier = Modifier,
        editorHeight: () -> Dp = { 192.dp },
        compactWheel: List<AppFabWheelItem> = emptyList(),
    ) {
        val state = AppFabState()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppFab provides state, LocalAnimationsEnabled provides true) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.align(Alignment.BottomCenter).then(pageInsets)) {
                            Spacer(Modifier.fillMaxWidth().testTag("chat-slot").then(anchor.slot()))
                        }
                        PublishFloatingBar(
                            AppFabSpec(HugeIcons.BubbleChat, "write", {}, wheel = compactWheel),
                            FloatingBarContent.ChatEditor(anchor,
                            FabComposer(
                                expanded = expanded.value, fullscreen = 0f, editorColor = Color.White,
                                opaqueColor = Color.White, ring = false, microphone = false,
                                noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                onBounds = {}, decoration = { Modifier }, water = { Modifier },
                                compact = compactWheel.isNotEmpty() && !expanded.value,
                                editor = { _, hit ->
                                    Spacer(Modifier.testTag("draft").fillMaxWidth().height(editorHeight()).then(hit))
                                },
                                ),
                            ),
                        )
                        AppFabHost(state)
                    }
                }
            }
        }
    }

    private fun chatBounds(tag: String = APP_FAB_TAG) =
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
                AppFabWheelItem(HugeIcons.BubbleChat, "choice$index", Color.Blue) { picks += index }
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
            expanded, FabAnchor(compose.density, ime.exclude(nav)),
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
        val state = AppFabState()
        val visible = mutableStateOf(true)
        val clicks = mutableListOf<String>()
        val icon = HugeIcons.BubbleChat
        state.presentFallback(AppFabSpec(icon, "fallback", {}))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppFab provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        ProvideAppFab(
                            icon, "save", { clicks += "save" },
                            sides = listOf(
                                AppFabSide(icon, "test", SpectrumColors.first()) { clicks += "test" },
                                AppFabSide(icon, "delete", SpectrumColors.last()) { clicks += "delete" },
                            ),
                            visible = visible.value,
                        )
                        AppFabHost(state)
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
        listOf(left, save, right, compose.onNodeWithContentDescription("fallback")).forEach { it.assertDoesNotExist() }
        compose.runOnIdle { assertSame(owner, state.active?.owner) }
        compose.runOnIdle { visible.value = true }
        save.performClick()
        compose.runOnIdle { assertEquals(listOf("test", "save", "delete", "save"), clicks) }
    }

    @Test
    fun `one body survives scroll, route gaps, wheel and editor changes`() {
        val route = mutableStateOf("home")
        val hidden = mutableStateOf(false)
        val expanded = mutableStateOf(false)
        val state = AppFabState { route.value }
        val anchor = FabAnchor()
        val clicks = mutableListOf<String>()
        val icon = HugeIcons.BubbleChat
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppFab provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalFabRoute provides "home") {
                            ProvideAppFab(
                                HugeIcons.MessageAdd01, "new", { clicks += "home" },
                                sides = List(4) { AppFabSide(icon, "side$it", Color.Blue) {} },
                                wheel = listOf(AppFabWheelItem(icon, "wheel", Color.Red) {}),
                            )
                        }
                        if (route.value == "chat") {
                            CompositionLocalProvider(LocalFabRoute provides "chat") {
                                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(anchor.slot()))
                                PublishFloatingBar(
                                    AppFabSpec(icon, "write", { clicks += "chat" }),
                                    FloatingBarContent.ChatEditor(anchor,
                                    FabComposer(
                                        expanded = expanded.value, fullscreen = 0f, editorColor = Color.White,
                                        opaqueColor = Color.White, ring = false, microphone = false,
                                        noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                        onBounds = {}, decoration = { Modifier }, water = { Modifier },
                                        editor = { _, _ -> Spacer(Modifier.height(96.dp).testTag("editor")) },
                                        ),
                                    ),
                                )
                            }
                        }
                        AppFabHost(state, hidden = hidden.value)
                    }
                }
            }
        }
        fun bodyId() = compose.onNodeWithTag(APP_FAB_TAG, useUnmergedTree = true).fetchSemanticsNode().id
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
        val state = AppFabState { route.value }
        val anchor = FabAnchor()
        val icon = HugeIcons.BubbleChat
        val homeDock = HomeDockSpec(
            topActions = listOf(
                AppFabWheelItem(icon, "search", Color.Blue) {},
                AppFabWheelItem(icon, "new", Color.Blue) {},
                AppFabWheelItem(icon, "view", Color.Blue) {},
            ),
            tabs = listOf(
                AppFabSide(icon, "conversations", Color.Blue) {},
                AppFabSide(icon, "stats", Color.Blue) {},
                AppFabSide(icon, "profile", Color.Blue) {},
            ),
            position = { 0f },
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppFab provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        if (route.value == "home") {
                            CompositionLocalProvider(LocalFabRoute provides "home") {
                                ProvideAppFab(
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
                                    AppFabSpec(icon, "write", {}),
                                    FloatingBarContent.ChatEditor(anchor,
                                    FabComposer(
                                        expanded = false, fullscreen = 0f, editorColor = Color.White,
                                        opaqueColor = Color.White, ring = false, microphone = false,
                                        noticeCount = 0, voiceLabel = "voice", startVoice = null,
                                        onBounds = {}, decoration = { Modifier }, water = { Modifier },
                                        compact = true,
                                        editor = { _, _ -> Spacer(Modifier.height(64.dp).testTag("editor")) },
                                        ),
                                    ),
                                )
                            }
                        }
                        AppFabHost(state)
                    }
                }
            }
        }
        fun bodyBounds() = compose.onNodeWithTag(APP_FAB_TAG, useUnmergedTree = true)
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

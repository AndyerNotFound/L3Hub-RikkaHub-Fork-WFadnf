package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ai.NewChatReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFabStateTest {
    private val icon = ImageVector.Builder(
        name = "test",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).build()

    private fun spec(label: String) = AppFabSpec(icon = icon, label = label, onClick = {})

    @Test
    fun `outgoing recomposition cannot steal the active route`() {
        val route = androidx.compose.runtime.mutableStateOf("home")
        val state = AppFabState { route.value }
        val home = Any()
        val chat = Any()
        state.present(home, spec("home"), "home")
        assertEquals("home", state.current?.label)
        route.value = "chat"
        assertNull(state.current)
        state.present(chat, spec("chat"), "chat", FabAnchor())
        state.present(home, spec("updated"), "home")
        assertEquals("chat", state.current?.label)
        route.value = "home"
        state.release(chat, "chat")
        assertEquals("updated", state.current?.label)
    }

    @Test
    fun `same page updates its own fab while other pages take over`() {
        val state = AppFabState()
        val firstPage = Any()
        val secondPage = Any()
        val second = spec("second")
        state.present(firstPage, spec("first"))
        state.present(firstPage, spec("updated"))
        assertEquals("updated", state.current?.label)
        state.present(secondPage, second)
        assertEquals(second, state.current)
    }

    @Test
    fun `leaving page only clears the fab it still owns`() {
        val state = AppFabState()
        val firstPage = Any()
        val secondPage = Any()
        val second = spec("second")
        state.present(firstPage, spec("first"))
        state.present(secondPage, second)
        state.release(firstPage)
        assertEquals(second, state.current)
        state.release(secondPage)
        assertNull(state.current)
    }
}

class FabNavigationSourceTest {
    private val main = FabSource(Rect(50f, 400f, 106f, 456f), 16f, Color.Blue)
    private val cell = FabSource(Rect(210f, 180f, 266f, 236f), 28f, Color.Red)

    @Test
    fun `wheel selection is consumed once and ordinary actions never borrow the main button`() {
        val state = AppFabState()
        state.mainSource = main
        assertNull(state.takeTransitionSource())
        state.wheelPick = cell
        assertEquals(cell, state.takeTransitionSource())
        assertNull(state.takeTransitionSource())
        assertEquals(main, state.mainSource)
    }

    @Test
    fun `missing source empty bounds and disabled animation keep normal navigation`() {
        val reveal = NewChatReveal()
        reveal.start("chat", null)
        assertFalse(reveal.reveals("chat"))
        reveal.start("chat", main.copy(bounds = Rect.Zero))
        assertNull(reveal.current)
        val disabled = NewChatReveal(enabled = false)
        disabled.start("chat", main)
        assertNull(disabled.current)
        assertEquals(1f, disabled.fabAlpha, 0f)
    }

    @Test
    fun `late cancellation cannot end the next reveal even for the same destination`() {
        val reveal = NewChatReveal()
        reveal.start("chat", main)
        val first = requireNotNull(reveal.current)
        reveal.start("chat", cell)
        reveal.finish(first)
        assertFalse(reveal.reveals("settings"))
        assertTrue(reveal.reveals("chat"))
        val second = requireNotNull(reveal.current)
        assertEquals(cell, second.source)
        assertEquals(0f, reveal.fabAlpha, 0f)
        reveal.finish(second)
        assertNull(reveal.current)
        assertEquals(1f, reveal.fabAlpha, 0f)
    }
}

class AppFabHiderTest {
    @Test
    fun scrollingHidesTheFabAndQuietTimeRevealsIt() {
        val hider = AppFabHider()
        assertFalse(hider.hidden)
        val before = hider.tick
        hider.onScroll()
        assertTrue(hider.hidden)
        assertTrue(hider.tick > before)
        hider.reveal()
        assertFalse(hider.hidden)
    }
}

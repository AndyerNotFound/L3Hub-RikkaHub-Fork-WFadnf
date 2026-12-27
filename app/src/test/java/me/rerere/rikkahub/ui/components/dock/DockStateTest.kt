package me.rerere.rikkahub.ui.components.dock

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DockStateTest {
    private val icon = ImageVector.Builder(
        name = "test",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).build()

    private fun spec(label: String) = DockActionSpec(icon = icon, label = label, onClick = {})

    @Test
    fun `outgoing recomposition cannot steal the active route`() {
        val route = androidx.compose.runtime.mutableStateOf("home")
        val state = DockState { route.value }
        val home = Any()
        val chat = Any()
        state.present(home, spec("home"), "home")
        assertEquals("home", state.current?.label)
        route.value = "chat"
        assertNull(state.current)
        state.present(chat, FloatingBarSpec(spec("chat"), FloatingBarContent.ChatEditor(DockAnchor())), "chat")
        state.present(home, spec("updated"), "home")
        assertEquals("chat", state.current?.label)
        assertTrue(state.active?.content is FloatingBarContent.ChatEditor)
        route.value = "home"
        assertEquals("updated", state.current?.label)
        assertNull(state.active?.content)
        state.release(chat, "chat")
        assertEquals("updated", state.current?.label)
    }

    @Test
    fun `same page updates its own fab while other pages take over`() {
        val state = DockState()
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
        val state = DockState()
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

class DockHiderTest {
    @Test
    fun scrollingHidesTheFabAndQuietTimeRevealsIt() {
        val hider = DockHider()
        assertFalse(hider.hidden)
        val before = hider.tick
        hider.onScroll()
        assertTrue(hider.hidden)
        assertTrue(hider.tick > before)
        hider.reveal()
        assertFalse(hider.hidden)
    }
}

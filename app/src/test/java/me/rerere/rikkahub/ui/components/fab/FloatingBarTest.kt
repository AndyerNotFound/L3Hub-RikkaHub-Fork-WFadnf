package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingBarTest {
    private val icon = ImageVector.Builder(
        name = "test",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).build()

    @Test
    fun homeAndChatAreContentModesOfOneBarClaim() {
        var route = "home"
        val state = AppFabState { route }
        val homeOwner = Any()
        val chatOwner = Any()
        val anchor = FabAnchor()
        val home = FloatingBarSpec(
            AppFabSpec(icon, "home", {}),
            FloatingBarContent.HomeNavigation(
                HomeDockSpec(emptyList(), List(3) { i -> AppFabSide(icon, "tab$i", Color.Blue) {} }) { 0f },
            ),
        )
        val chat = FloatingBarSpec(
            AppFabSpec(icon, "chat", {}),
            FloatingBarContent.ChatEditor(anchor),
        )
        state.present(homeOwner, home, "home")
        state.present(chatOwner, chat, "chat")
        assertSame(home.content, state.active?.content)
        route = "chat"
        assertSame(chat.content, state.active?.content)
        state.present(chatOwner, home, "chat")
        assertTrue(state.active?.content is FloatingBarContent.HomeNavigation)
        assertEquals(0f, state.composerExpansion("chat"))
        state.present(chatOwner, chat, "chat")
        assertTrue(state.active?.content is FloatingBarContent.ChatEditor)
        state.release(homeOwner, "home")
        assertEquals("chat", state.current?.label)
    }

    @Test
    fun presentationOnlyStripsAllCallbacksFromRetainedBar() {
        var taps = 0
        val home = FloatingBarSpec(
            AppFabSpec(icon, "action", { taps++ }, wheel = listOf(AppFabWheelItem(icon, "w", Color.Red) { taps++ })),
            FloatingBarContent.HomeNavigation(
                HomeDockSpec(
                    listOf(AppFabWheelItem(icon, "top", Color.Blue) { taps++ }),
                    List(3) { AppFabSide(icon, "tab", Color.Blue) { taps++ } },
                ) { 0f },
            ),
        )
        val inert = home.presentationOnly()
        inert.action.onClick()
        assertTrue(inert.action.wheel.isEmpty())
        val content = inert.content as FloatingBarContent.HomeNavigation
        content.dock.topActions.single().onClick()
        content.dock.tabs.forEach { it.onClick() }
        assertEquals(0, taps)
        assertTrue(inert.content != home.content)
    }
}

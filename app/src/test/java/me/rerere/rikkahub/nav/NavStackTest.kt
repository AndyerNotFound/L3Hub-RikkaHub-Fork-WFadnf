package me.rerere.rikkahub.nav

import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStackTest {
    private val chat = Screen.Chat(id = "chat-1")
    private val stack = mutableListOf<NavKey>(chat)
    private val navigator = Navigator(stack)

    @Test
    fun `single top ignores a repeated press but pushes a different destination`() {
        repeat(2) { navigator.navigate(Screen.Setting) { launchSingleTop = true } }
        navigator.navigate(Screen.SettingModels) { launchSingleTop = true }
        assertEquals(listOf(chat, Screen.Setting, Screen.SettingModels), stack)
    }

    @Test
    fun `pop up to uses the topmost match and respects inclusive and single top`() {
        stack.addAll(listOf(Screen.Setting, Screen.SettingProvider, Screen.Setting, Screen.SettingModels))
        navigator.navigate(Screen.Setting) {
            popUpTo(Screen.Setting)
            launchSingleTop = true
        }
        assertEquals(listOf(chat, Screen.Setting, Screen.SettingProvider, Screen.Setting), stack)
        navigator.navigate(Screen.SettingModels) { popUpTo(Screen.Setting) { inclusive = true } }
        assertEquals(listOf(chat, Screen.Setting, Screen.SettingProvider, Screen.SettingModels), stack)
        navigator.navigate(Screen.History) { popUpTo(Screen.Profile) }
        assertEquals(5, stack.size)
    }

    @Test
    fun `IM keeps home below the selected chat and cannot pop past home`() {
        navigator.navigate(Screen.Setting)
        navigator.applyImMode(true)
        assertEquals(listOf(Screen.Home, chat, Screen.Setting), stack)
        val selected = Screen.Chat("chat-2", assistantId = "assistant")
        navigator.navigateToChat(selected)
        assertEquals(listOf(Screen.Home, selected), stack)
        assertEquals(selected, navigator.currentChat)
        repeat(2) { navigator.popBackStack() }
        assertEquals(listOf(Screen.Home), stack)
    }

    @Test
    fun `back inside a card pops its nested screen before closing the window`() {
        val host = CardHost(Screen.SettingPreferences)
        val childStack = mutableListOf<NavKey>(host.root)
        val child = Navigator(childStack, host)
        child.navigate(Screen.SettingPreferencesUI)
        child.applyImMode(true)
        child.popBackStack()
        assertEquals(listOf(host.root), childStack)
        assertEquals(0, host.closes)
        child.popBackStack()
        assertEquals(1, host.closes)
        assertEquals(listOf(host.root), childStack)
    }

    @Test
    fun `quick start returns the requested chat to the main navigator`() {
        val host = CardHost(Screen.QuickStart)
        val childStack = mutableListOf<NavKey>(host.root)
        val selected = Screen.Chat("new", assistantId = "selected")
        Navigator(childStack, host).navigateToChat(selected)
        assertEquals(selected, host.requestedChat)
        assertEquals(listOf(Screen.QuickStart), childStack)
    }

    private class CardHost(override val root: Screen) : Navigator.ChildHost {
        var closes = 0
        var requestedChat: Screen.Chat? = null

        override fun close() {
            closes++
        }

        override fun openChat(chat: Screen.Chat) {
            requestedChat = chat
        }
    }

    @Test
    fun `leaving IM from profile restores a chat root and preserves settings`() {
        navigator.clearAndNavigate(Screen.Home)
        navigator.navigate(Screen.Profile)
        navigator.navigate(Screen.Setting)
        navigator.applyImMode(false)
        assertTrue(stack.first() is Screen.Chat)
        assertEquals(listOf(Screen.Profile, Screen.Setting), stack.drop(1))
        navigator.navigateToChat(chat)
        navigator.popBackStack()
        assertEquals(listOf(chat), stack)
    }
}

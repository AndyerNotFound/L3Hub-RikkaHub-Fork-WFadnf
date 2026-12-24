package me.rerere.rikkahub.nav

import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.HomeRequest
import me.rerere.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `a fresh IM chat uses the same home navigation stack as a selected chat`() {
        val mainStack = mutableListOf<NavKey>(Screen.Home)
        val main = Navigator(mainStack)
        val fresh = Screen.Chat("fresh", assistantId = "selected")

        main.navigateToChat(fresh)

        assertEquals(listOf(Screen.Home, fresh), mainStack)
        assertEquals(fresh, main.currentChat)
        main.popBackStack()
        assertEquals(listOf(Screen.Home), mainStack)
    }

    @Test
    fun `IM keeps home below the selected chat and cannot pop past home`() {
        stack.add(0, Screen.Home)
        navigator.navigate(Screen.Setting)
        assertEquals(listOf(Screen.Home, chat, Screen.Setting), stack)
        val selected = Screen.Chat("chat-2", assistantId = "assistant")
        navigator.navigateToChat(selected)
        assertEquals(listOf(Screen.Home, selected), stack)
        assertEquals(selected, navigator.currentChat)
        repeat(2) { navigator.popBackStack() }
        assertEquals(listOf(Screen.Home), stack)
    }

    @Test
    fun `chat activity uses IM controls without a second home or settings theme`() {
        val host = CardHost(chat)
        val childStack = mutableListOf<NavKey>(host.root)
        val child = Navigator(childStack, host)
        assertTrue(child.isImMode)
        assertEquals(chat, child.currentChat)
        assertFalse(child.isSettingsSubpage(Screen.AssistantDetail("id")))
        child.navigate(Screen.AssistantDetail("id"))
        child.popBackStack()
        assertEquals(0, host.closes)
        child.popBackStack()
        assertEquals(1, host.closes)
        assertEquals(listOf(chat), childStack)
    }

    @Test
    fun `back inside a card pops its nested screen before closing the window`() {
        val host = CardHost(Screen.SettingPreferences)
        val childStack = mutableListOf<NavKey>(host.root)
        val child = Navigator(childStack, host)
        child.navigate(Screen.SettingPreferencesUI)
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

    @Test
    fun `shared pages only use the settings layout below settings or in a card window`() {
        val shared = listOf(Screen.Assistant, Screen.AssistantDetail("id"), Screen.Extensions, Screen.Backup, Screen.Log)
        shared.forEach { assertFalse(navigator.isSettingsSubpage(it)) }
        navigator.navigate(Screen.Setting)
        shared.forEach { assertTrue(navigator.isSettingsSubpage(it)) }
        navigator.popBackStack()
        shared.forEach { assertFalse(navigator.isSettingsSubpage(it)) }

        val host = CardHost(Screen.Assistant)
        val child = Navigator(mutableListOf(host.root), host)
        assertTrue(child.isSettingsSubpage(host.root))
        assertTrue(child.isSettingsSubpage(Screen.AssistantMemory("id")))
        assertFalse(child.isSettingsSubpage(chat))
    }

    @Test
    fun `settings shortcuts keep their layout without changing the main screens`() {
        assertTrue(navigator.isSettingsSubpage(Screen.SettingPreferencesUI))
        assertTrue(navigator.isSettingsSubpage(Screen.SettingProviderDetail("provider")))
        assertFalse(navigator.isSettingsSubpage(Screen.Setting))
        assertFalse(navigator.isSettingsSubpage(Screen.Home))
        assertFalse(navigator.isSettingsSubpage(chat))
    }

    @Test
    fun `fallback actions cross child windows without inserting an extra home`() {
        val mainStack = mutableListOf<NavKey>(Screen.Home, chat, Screen.Assistant)
        val main = Navigator(mainStack)
        val host = CardHost(Screen.Setting)
        val childStack = mutableListOf<NavKey>(host.root, Screen.SettingProvider)
        val child = Navigator(childStack, host)
        for (request in HomeRequest.entries) {
            child.openHome(request)
            assertEquals(listOf(Screen.Setting, Screen.SettingProvider), childStack)
            assertEquals(request, host.requestedHome)
            assertEquals(null, child.consumeHomeRequest())
            main.openHome(requireNotNull(host.requestedHome))
            assertEquals(listOf(Screen.Home), mainStack)
            assertEquals(request, main.consumeHomeRequest())
            assertEquals(null, main.consumeHomeRequest())
        }
    }

    @Test
    fun `wheel activity keeps shared pages outside settings and closes only at its root`() {
        val host = CardHost(Screen.Assistant, isSettingsWindow = false)
        val stack = mutableListOf<NavKey>(host.root)
        val child = Navigator(stack, host)
        assertFalse(child.isSettingsSubpage(Screen.Assistant))
        assertTrue(child.isCurrent(Screen.Assistant))
        child.navigate(Screen.AssistantDetail("id"))
        assertFalse(child.isCurrent(Screen.Assistant))
        child.popBackStack()
        assertEquals(0, host.closes)
        child.popBackStack()
        assertEquals(1, host.closes)
        assertEquals(listOf(Screen.Assistant), stack)
        assertEquals(null, host.requestedHome)
    }

    private class CardHost(
        override val root: Screen,
        override val isSettingsWindow: Boolean = root !is Screen.Chat,
    ) : Navigator.ChildHost {
        var requestedHome: HomeRequest? = null

        override fun openHome(request: HomeRequest) {
            requestedHome = request
        }

        var closes = 0
        var requestedChat: Screen.Chat? = null

        override fun close() {
            closes++
        }

        override fun openChat(chat: Screen.Chat) {
            requestedChat = chat
        }
    }
}

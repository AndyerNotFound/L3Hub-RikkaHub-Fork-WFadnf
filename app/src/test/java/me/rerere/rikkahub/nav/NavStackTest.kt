package me.rerere.rikkahub.nav

import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.routeNavEntry
import me.rerere.rikkahub.ui.context.HomeRequest
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.context.ensureHomeRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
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

    private fun assertChatStack(stack: List<NavKey>, request: Screen.Chat): Screen.Chat {
        val page = stack.last() as Screen.Chat
        assertEquals(listOf(Screen.Home, page), stack)
        assertEquals(request.copy(entryId = null), page.copy(entryId = null))
        assertFalse(page.entryId.isNullOrBlank())
        return page
    }

    @Test
    fun `generic chat navigation respects pop up to and single top before allocating a key`() {
        val entries = mutableListOf<NavKey>(Screen.Home)
        val main = Navigator(entries)
        main.navigate(chat)
        val original = assertChatStack(entries, chat)
        main.navigate(Screen.History)
        main.navigate(chat) {
            popUpTo(chat)
            launchSingleTop = true
        }
        assertSame(original, assertChatStack(entries, chat))
        main.navigate(chat) { popUpTo(chat) { inclusive = true } }
        val replacement = assertChatStack(entries, chat)
        assertNotEquals(original.entryId, replacement.entryId)
        main.clearAndNavigate(replacement)
        assertEquals(1, entries.size)
        assertNotEquals(replacement.entryId, requireNotNull(main.currentChat).entryId)
    }

    @Test
    fun `notification and child result reuse the mounted page even below other destinations`() {
        val entries = mutableListOf<NavKey>(Screen.Home)
        val main = Navigator(entries)
        val request = chat.copy(assistantId = "assistant")
        main.navigateToChat(request)
        val original = assertChatStack(entries, request)
        main.navigate(Screen.History)
        main.navigate(Screen.MessageSearch)

        // onNewIntent uses a fresh Navigator over the same stack and only receives the ID.
        Navigator(entries).navigateToChat(Screen.Chat(chat.id))
        assertSame(original, assertChatStack(entries, request))
        main.navigateToChat(request.copy())
        main.navigateToChat(chat)
        assertSame(original, main.currentChat)
    }

    @Test
    fun `reopening a popped chat or switching away and back never reuses an outgoing key`() {
        val entries = mutableListOf<NavKey>(Screen.Home)
        val main = Navigator(entries)
        fun open(request: Screen.Chat): Any {
            main.navigateToChat(request)
            val page = assertChatStack(entries, request)
            val key = routeNavEntry(page, emptyMap()).contentKey
            assertTrue(key is String)
            assertEquals(key, routeNavEntry(page, emptyMap()).contentKey)
            return key
        }
        val first = open(chat)
        val popped = requireNotNull(main.currentChat)
        main.popBackStack()
        val second = open(popped)
        val other = open(Screen.Chat("chat-2"))
        val third = open(chat)
        assertEquals(4, setOf(first, second, other, third).size)
    }

    @Test
    fun `same chat accepts new message targets attachments text and assistant arguments`() {
        val entries = mutableListOf<NavKey>(Screen.Home)
        val main = Navigator(entries)
        for (request in listOf(
            chat.copy(nodeId = "message"), chat.copy(files = listOf("attachment")),
            chat.copy(text = "shared"), chat.copy(assistantId = "selected"),
        )) {
            main.openHome(HomeRequest.Conversations)
            main.navigateToChat(chat)
            val previous = requireNotNull(main.currentChat)
            main.navigateToChat(request)
            val page = assertChatStack(entries, request)
            assertNotEquals(previous.entryId, page.entryId)
        }
    }

    @Test
    fun `a fresh IM chat uses the same home navigation stack as a selected chat`() {
        val mainStack = mutableListOf<NavKey>(Screen.Home)
        val main = Navigator(mainStack)
        val fresh = Screen.Chat("fresh", assistantId = "selected")

        main.navigateToChat(fresh)

        assertSame(assertChatStack(mainStack, fresh), main.currentChat)
        main.popBackStack()
        assertEquals(listOf(Screen.Home), mainStack)
    }

    @Test
    fun `main stacks restored from old state get home at the bottom`() {
        val restored = mutableListOf<NavKey>(Screen.Setting, Screen.Backup)
        assertTrue(ensureHomeRoot(restored))
        assertEquals(listOf(Screen.Home, Screen.Setting, Screen.Backup), restored)
        assertFalse(ensureHomeRoot(restored))
    }

    @Test
    fun `opening a chat from a legacy non-home stack rebuilds an IM stack`() {
        val restored = mutableListOf<NavKey>(Screen.Setting, Screen.Backup)
        val main = Navigator(restored)
        val selected = Screen.Chat("chat-3")

        main.navigateToChat(selected)

        assertChatStack(restored, selected)
        assertTrue(main.isImMode)
    }

    @Test
    fun `home request recovers from a legacy non-home stack`() {
        val restored = mutableListOf<NavKey>(Screen.Setting, Screen.Backup)
        val main = Navigator(restored)

        main.openHome(HomeRequest.Conversations)

        assertEquals(listOf(Screen.Home), restored)
        assertEquals(HomeRequest.Conversations, main.consumeHomeRequest())
    }

    @Test
    fun `IM keeps home below the selected chat and cannot pop past home`() {
        stack.add(0, Screen.Home)
        navigator.navigate(Screen.Setting)
        assertEquals(listOf(Screen.Home, chat, Screen.Setting), stack)
        val selected = Screen.Chat("chat-2", assistantId = "assistant")
        navigator.navigateToChat(selected)
        assertSame(assertChatStack(stack, selected), navigator.currentChat)
        repeat(2) { navigator.popBackStack() }
        assertEquals(listOf(Screen.Home), stack)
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
        assertTrue(child.isCurrent(Screen.Assistant))
        child.navigate(Screen.AssistantSettings("id"))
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

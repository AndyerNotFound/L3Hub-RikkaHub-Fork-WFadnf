package me.rerere.rikkahub.nav

import me.rerere.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 逻辑栈的规则。
 *
 * 这里盯的是首页的身份：它必须是栈根，而且只有它。早先首页被当成「入口不是一层」，
 * 从它往里走会被弹掉 —— 于是「首页 → 历史」的返回直接退出应用。
 * 下面几条断言就是那条旧规则的墓碑。
 */
class NavStackTest {

    private val home = Screen.Home()
    private val chat = Screen.Chat(id = "chat-1")
    private val setting = Screen.Setting
    private val providers = Screen.SettingProvider
    private val models = Screen.SettingModels

    @Test
    fun `push appends a new page`() {
        assertEquals(listOf(home, setting), NavStack.push(listOf(home), setting))
    }

    @Test
    fun `pushing from home keeps home in the stack`() {
        // 首页是根：从它进历史页，首页仍留在栈底，返回才回得来
        assertEquals(
            listOf(home, Screen.History),
            NavStack.push(listOf(home), Screen.History),
        )
    }

    @Test
    fun `pushing onto an empty stack starts from home`() {
        assertEquals(listOf(home, setting), NavStack.push(emptyList(), setting))
    }

    @Test
    fun `single top ignores a repeated press`() {
        val stack = listOf(home, setting)
        assertEquals(stack, NavStack.push(stack, setting, singleTop = true))
    }

    @Test
    fun `single top still pushes a different page`() {
        val stack = listOf(home, setting)
        assertEquals(listOf(home, setting, models), NavStack.push(stack, models, singleTop = true))
    }

    @Test
    fun `pop up to keeps the target and appends`() {
        val stack = listOf(home, setting, providers)
        assertEquals(
            listOf(home, setting, models),
            NavStack.popUpTo(stack, target = setting, inclusive = false, screen = models, singleTop = true),
        )
    }

    @Test
    fun `inclusive pop up to drops the target as well`() {
        val stack = listOf(home, setting, providers)
        assertEquals(
            listOf(home, setting),
            NavStack.popUpTo(stack, target = setting, inclusive = true, screen = setting, singleTop = true),
        )
    }

    // 目标不在栈里时按"只入栈"处理，不悄悄退化成裁剪到某个近似位置
    @Test
    fun `missing pop up target only pushes`() {
        val stack = listOf(home)
        assertEquals(
            listOf(home, models),
            NavStack.popUpTo(stack, target = setting, inclusive = false, screen = models, singleTop = false),
        )
    }

    @Test
    fun `pop up target found more than once uses the topmost one`() {
        val stack = listOf(home, setting, providers, setting, models)
        assertEquals(
            listOf(home, setting, providers, setting, providers),
            NavStack.popUpTo(stack, target = setting, inclusive = false, screen = providers, singleTop = false),
        )
    }

    @Test
    fun `replace all keeps home at the bottom`() {
        // 换会话换的是首页之上那一段，不是首页本身
        assertEquals(listOf(home, chat), NavStack.replaceAll(chat))
    }

    @Test
    fun `replace all with home leaves a single page`() {
        assertEquals(listOf(home), NavStack.replaceAll(home))
    }

    @Test
    fun `pop never empties the stack`() {
        val single = listOf(home)
        assertSame(single, NavStack.pop(single))
        assertEquals(listOf(home), NavStack.pop(listOf(home, setting)))
    }

    @Test
    fun `going home drops everything above it`() {
        val stack = listOf(home, Screen.History, Screen.Assistant, setting)
        assertEquals(listOf(home), NavStack.toHome(stack))
    }

    @Test
    fun `going home twice does not stack two homes`() {
        val once = NavStack.toHome(listOf(home, setting))
        assertEquals(listOf(home), NavStack.toHome(once))
    }

    // 首页带着 fromChatId 时仍要被 popUpTo 认出来：只按类型比，不按字段比。
    // 认不出来的话，「点一条会话」会把会话一层层叠上去，返回要按好几次
    @Test
    fun `pop up to home matches a home carrying a chat id`() {
        val stack = listOf(Screen.Home(fromChatId = "chat-1"), Screen.Chat(id = "chat-1"))
        val next = NavStack.popUpTo(
            stack = stack,
            target = Screen.Home(),
            inclusive = false,
            screen = Screen.Chat(id = "chat-2"),
            singleTop = false,
        )
        assertEquals(listOf(Screen.Home(fromChatId = "chat-1"), Screen.Chat(id = "chat-2")), next)
    }

    // 连点几行会话不该叠成多层：栈顶是会话就先换掉
    @Test
    fun `opening a conversation replaces the previous one`() {
        val stack = listOf(home, Screen.Chat(id = "a"))
        assertEquals(
            listOf(home, Screen.Chat(id = "b")),
            NavStack.openConversation(stack, Screen.Chat(id = "b")),
        )
    }

    @Test
    fun `opening a conversation keeps other pages above home`() {
        val stack = listOf(home, Screen.History, Screen.Chat(id = "a"))
        assertEquals(
            listOf(home, Screen.History, Screen.Chat(id = "b")),
            NavStack.openConversation(stack, Screen.Chat(id = "b")),
        )
    }
}

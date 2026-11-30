package me.rerere.rikkahub.ui.activity

import me.rerere.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 哪一页该落在哪个窗口。
 *
 * <p>这条判据决定「点一下是换页还是开新窗口」。写错的后果很难在界面上看见 ——
 * 只有从某个特定页面进去时才会跳错窗口，而那时候用户已经点开了两层。
 *
 * <p>所以它被抽成纯函数（[windowOwnerOf]），在 JVM 上直接断言，
 * 不依赖 Activity、Decompose 或 Compose。
 */
class RouteOwnerTest {

    @Test
    fun `home top level entries open their own window`() {
        val entries = listOf(
            Screen.History,
            Screen.Favorite,
            Screen.Assistant,
            Screen.ImageGen,
            Screen.Stats,
            Screen.Translator,
            Screen.MessageSearch,
            Screen.MediaCreationSessions,
        )
        entries.forEach { screen ->
            assertEquals(
                "$screen 应该开独立窗口",
                WindowOwner.DESTINATION,
                windowOwnerOf(screen),
            )
        }
    }

    @Test
    fun `settings has its own window`() {
        assertEquals(WindowOwner.SETTINGS, windowOwnerOf(Screen.Setting))
    }

    @Test
    fun `conversation pages belong to the host window`() {
        // 会话页要读主窗口上的键盘音量滚动注册表，语音浮窗也挂在主窗口
        assertEquals(
            WindowOwner.HOST,
            windowOwnerOf(Screen.Chat(id = "conversation-id")),
        )
        // 首页是主窗口逻辑栈的根，不是独立窗口：它一有自己的窗口就会有两份列表状态
        assertEquals(WindowOwner.HOST, windowOwnerOf(Screen.Home()))
        assertEquals(WindowOwner.HOST, windowOwnerOf(Screen.ShareHandler(text = "hi")))
    }

    @Test
    fun `every top level route has an owner that opens a window`() {
        // 白名单里出现 STAY 就说明漏配了：那一页会被塞进当前窗口，
        // 于是「从设置点助手」和「从侧边栏点助手」落点不一样
        listOf(
            Screen.History,
            Screen.Favorite,
            Screen.Assistant,
            Screen.ImageGen,
            Screen.Stats,
            Screen.Translator,
            Screen.MessageSearch,
            Screen.MediaCreationSessions,
        ).forEach { screen ->
            assertNotEquals(
                "$screen 在顶层入口清单里，不该留在当前窗口",
                WindowOwner.STAY,
                windowOwnerOf(screen),
            )
        }
    }

    @Test
    fun `drill down pages stay in the current window`() {
        val drillDowns = listOf(
            Screen.AssistantDetail(id = "a"),
            Screen.AssistantMemory(id = "a"),
            Screen.MediaCreation(id = "m"),
            Screen.SettingModels,
            Screen.SettingMedia,
            Screen.Backup,
            Screen.Log,
        )
        drillDowns.forEach { screen ->
            assertEquals(
                "$screen 不该跳出当前窗口",
                WindowOwner.STAY,
                windowOwnerOf(screen),
            )
        }
    }
}

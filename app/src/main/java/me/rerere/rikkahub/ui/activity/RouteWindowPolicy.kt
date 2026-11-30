package me.rerere.rikkahub.ui.activity

import me.rerere.rikkahub.Screen

/**
 * 一个目的地该由哪个窗口承担。
 *
 * <p>纯函数，不碰 Activity、Decompose、Compose —— 所以能在 JVM 上直接断言。
 * 这条判断决定「点一下是换页还是开新窗口」，写错的后果只有从某个特定页面进去时才看得见，
 * 而那时候用户已经点开了两层，很难回头定位。
 */
enum class WindowOwner {
    /** 主窗口 [me.rerere.rikkahub.RouteActivity]：会话页、侧边栏、分享页只在那里成立 */
    HOST,

    /** 设置窗口 */
    SETTINGS,

    /** 侧边栏那八个入口共用的窗口 */
    DESTINATION,

    /** 留在当前窗口：下钻页跟着调用它的那一页走 */
    STAY,
}

/**
 * 顶层入口清单。
 *
 * <p>只有这些页会被分到某个窗口去；其余（助手详情、媒体创建、设置分区……
 * 所有下钻页）一律留在当前窗口，跟着当前窗口的栈走。
 *
 * <p>列成白名单而不是按前缀猜：猜法一改，下钻页就会开始莫名跳出窗口，
 * 而那种问题只在「从某个特定页面进去」时才出现。
 */
private val TOP_LEVEL_ROUTES: Set<Screen> = setOf(
    Screen.History,
    Screen.Favorite,
    Screen.Assistant,
    Screen.ImageGen,
    Screen.Stats,
    Screen.Translator,
    Screen.MessageSearch,
    Screen.MediaCreationSessions,
)

/**
 * 这一页归谁。
 *
 * <p>先认设置（它有自己的一类，窗口要多挂一条左栏判据），再看白名单，
 * 最后单独处理三个「只在主窗口成立」的页，其余都是 [WindowOwner.STAY]。
 */
fun windowOwnerOf(screen: Screen): WindowOwner = when {
    screen == Screen.Setting -> WindowOwner.SETTINGS
    screen in TOP_LEVEL_ROUTES -> WindowOwner.DESTINATION
    // 会话、侧边栏、分享都是「主层级」：各自有自己的窗口，但归同一类。
    // 具体开哪个 Activity 由 NavActivity.intent 按页分（侧栏 → SidebarActivity，
    // 会话与分享 → ChatActivity）—— 这一条只回答「是不是这一层的东西」
    screen is Screen.Chat || screen is Screen.Sidebar || screen is Screen.ShareHandler ->
        WindowOwner.HOST
    else -> WindowOwner.STAY
}

/**
 * 跨窗口传路由用的 extra 键。
 *
 * <p>主窗口与独立窗口共用这一个：两处各写一份字符串常量，改了一边忘了另一边，
 * 症状是「点进去是空白页」而不是编译错误 —— 这种错最难查。
 */
internal const val EXTRA_ROUTE_SCREEN = "routeScreen"

/** 跨窗口要求「换掉整条栈」而不是「往上加一页」。 */
internal const val EXTRA_REPLACE_STACK = "replaceStack"

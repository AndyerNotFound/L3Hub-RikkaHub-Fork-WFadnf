package me.rerere.rikkahub.ui.activity

import android.content.Context
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.routeIntent
import me.rerere.rikkahub.ui.context.NavigateOptionsBuilder
import me.rerere.rikkahub.ui.context.Navigator

/**
 * 会跨窗口的导航器。
 *
 * <p>普通 [Navigator] 只管一条栈；这个多问一句「这一页归哪个窗口」，
 * 该换窗口就换窗口，该留就留。所有窗口共用同一份判断，所以「从聊天页点历史」和
 * 「从侧边栏点历史」最后落在同一个地方 —— 两条路径各写一套是这类界面最典型的裂缝。
 *
 * <p>三条规则：
 *
 * <p>一、[WindowOwner.STAY] 与「等于自己这一类」的页，交给底层栈。
 *
 * <p>二、[WindowOwner.HOST] 的页（会话、侧边栏、分享）在主窗口里才成立。
 * 独立窗口碰到它就把路由交还主窗口，然后自己退出 —— 会话页要读主窗口上的键盘音量滚动
 * 注册表，语音浮窗也挂在那里。
 *
 * <p>三、其余（设置、八个侧边栏入口）各自开一个窗口。**本窗口不退出**：
 * 从设置里点「助手」，返回该回到设置，而不是回到侧边栏。
 *
 * <p>设置窗口要把 [crossWindow] 关掉：它的左栏本身就是「换分区」的开关，
 * 从设置里点「助手」必须留在同一个窗口里换中列 —— 开一个新窗口的话，
 * 左栏还在背后指着原来的分区，两层界面互相矛盾。
 *
 * @param self 本窗口属于哪一类。[WindowOwner.HOST] 表示这是主窗口
 * @param crossWindow 要不要把不属于本窗口的顶层入口交给别的窗口
 * @param depth 本窗口栈的深度，判断「返回」是弹栈还是关窗口
 * @param closeSelf 关掉本窗口
 */
internal class WindowAwareNavigator(
    private val delegate: Navigator,
    private val self: WindowOwner,
    private val context: Context,
    private val crossWindow: Boolean,
    private val depth: () -> Int,
    private val closeSelf: () -> Unit,
) : Navigator {

    override fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit) {
        // 不用 when：其中一支是「等于本窗口这一类」，那是运行期的值，
        // 编译器看不出覆盖了几种情况，写 when 反而要挂一个永远走不到的 else
        val owner = windowOwnerOf(screen)
        when {
            !crossWindow -> delegate.navigate(screen, builder)
            owner == WindowOwner.STAY || owner == self -> delegate.navigate(screen, builder)

            // 主窗口碰到 HOST 页就是原地入栈：它自己就是 HOST，
            // 再 startActivity 一次等于把自己又开一层
            owner == WindowOwner.HOST && self == WindowOwner.HOST ->
                delegate.navigate(screen, builder)

            // 独立窗口碰到 HOST 页：把路由交还主窗口，自己收掉 ——
            // 会话页要读主窗口上的键盘音量滚动注册表，语音浮窗也挂在那里
            owner == WindowOwner.HOST -> {
                context.startActivity(routeIntent(context, screen))
                closeSelf()
            }

            // 另一个独立窗口接这一页，本窗口留在它下面：
            // 从设置里点「助手」，返回该回到设置，而不是回到侧边栏
            else -> context.startActivity(NavActivity.intent(context, owner, screen))
        }
    }

    override fun clearAndNavigate(screen: Screen) {
        // 「换掉整条栈」只在同一个窗口里有意义；跨窗口的语义是「开那个窗口」，
        // 那边从自己的栈底开始，本窗口的栈不该被隔空清掉
        val owner = windowOwnerOf(screen)
        if (!crossWindow || owner == WindowOwner.STAY || owner == self) {
            delegate.clearAndNavigate(screen)
        } else if (owner == WindowOwner.HOST) {
            // 交还主窗口，并且明确要求「换掉整条栈」：从历史页点一个会话，
            // 主窗口该整条换成那个会话，而不是把会话压在历史上面
            context.startActivity(routeIntent(context, screen, replaceStack = true))
            closeSelf()
        } else {
            navigate(screen) {}
        }
    }

    override fun popBackStack() {
        // 栈底再返回就是关窗口。页面顶栏那颗返回箭头读的就是这里，
        // 不接这一下，点它什么也不会发生 —— 用户会以为界面卡住了
        if (depth() > 1) delegate.popBackStack() else closeSelf()
    }
}

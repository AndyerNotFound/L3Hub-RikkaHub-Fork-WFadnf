package me.rerere.rikkahub.ui.context

import androidx.compose.runtime.compositionLocalOf
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.nav.NavStack
import me.rerere.rikkahub.nav.RootComponent

/**
 * 导航入口（页面只认这一层）。
 *
 * 只有一条历史，所以只有一种入口：navigate 往历史尾部加一页，pop 弹一格。这一页最后落在
 * 哪一列由铺开方式决定（见 [me.rerere.rikkahub.nav.NavProjection]），调用方不需要先想想
 * 自己站在第几栏。
 * 拆成接口是为了让导出图之类的离线上下文也能塞一个空实现。
 */
interface Navigator {
    fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit = {})
    fun clearAndNavigate(screen: Screen)
    fun popBackStack()
}

/**
 * 唯一的导航器。所有栈操作都落在同一条历史上：
 *
 * - 普通前进：尾部加一页（[NavStack.push]，[NavigateOptionsBuilder.launchSingleTop] 时压掉重复）。
 *   首页是栈根，从它往里走不会把它弹掉
 * - 换分区 / 原地重进：先退到目标再入栈（[NavStack.popUpTo]）
 * - 回首页：把首页之上那一段收掉（[NavStack.toHome]）
 * - 清空重建：整条历史换成「首页 + 一页」（[NavStack.replaceAll]）
 */
class AppNavigator(private val component: RootComponent) : Navigator {

    override fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit) {
        val options = NavigateOptionsBuilder().apply(builder)
        // 刚点的那一行要与这一页绑在一起：转场那边按「这一页是不是绑过的那一页」
        // 决定要不要从那一行展开。窗口外的导航（WindowAwareNavigator 走 startActivity）
        // 不会经过这里，所以别的窗口不会误用本窗口的矩形
        component.containerTransform.bind(screen)
        component.navigate { current ->
            val target = options.popUpToScreen
            when {
                target != null -> NavStack.popUpTo(
                    stack = current,
                    target = target,
                    inclusive = options.popUpToInclusive,
                    screen = screen,
                    singleTop = options.launchSingleTop,
                )

                // 打开会话：栈顶已经是会话就换掉它，不叠层。
                // 首页是栈根，这一条不会碰到它
                screen is Screen.Chat -> NavStack.openConversation(current, screen)

                // 其余页正常前进。首页是栈根，从它往里走不会把它弹掉 ——
                // 弹掉的话「首页 → 历史」返回就直接退出应用了
                else -> NavStack.push(
                    stack = current,
                    screen = screen,
                    singleTop = options.launchSingleTop,
                )
            }
        }
    }

    override fun clearAndNavigate(screen: Screen) {
        component.navigate { NavStack.replaceAll(screen) }
    }

    override fun popBackStack() {
        component.pop()
    }
}

class NavigateOptionsBuilder {
    internal var popUpToScreen: Screen? = null
    internal var popUpToInclusive: Boolean = false
    var launchSingleTop: Boolean = false

    fun popUpTo(screen: Screen, builder: PopUpToBuilder.() -> Unit = {}) {
        val options = PopUpToBuilder().apply(builder)
        popUpToScreen = screen
        popUpToInclusive = options.inclusive
    }
}

class PopUpToBuilder {
    var inclusive: Boolean = false
}

val LocalNavController = compositionLocalOf<Navigator> {
    error("No Navigator provided")
}

package me.rerere.rikkahub.ui.context

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
import kotlin.uuid.Uuid
import me.rerere.rikkahub.Screen

enum class HomeRequest { Stats, Conversations, Profile, NewChat }

class Navigator(
    private val backStack: MutableList<NavKey>,
    private val childHost: ChildHost? = null,
    private val onBeforePop: () -> Unit = {},
) {
    /** 独立窗口只持有自己的下钻栈。 */
    interface ChildHost {
        val root: Screen?
        val isSettingsWindow: Boolean get() = false
        val isSettingsHomeWindow: Boolean get() = false
        fun openHome(request: HomeRequest)
        fun close()
        fun openChat(chat: Screen.Chat)
    }

    fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit = {}) {
        val options = NavigateOptionsBuilder().apply(builder)

        options.popUpToScreen?.let { target ->
            val targetIndex = backStack.indexOfLast { it.matchesDestination(target) }
            if (targetIndex != -1) {
                val removeFromIndex = if (options.popUpToInclusive) targetIndex else targetIndex + 1
                repeat(backStack.size - removeFromIndex) {
                    backStack.removeLastOrNull()
                }
            }
        }

        if (options.launchSingleTop && isCurrent(screen)) {
            return
        }

        backStack.add(screen.forPush())
    }

    fun clearAndNavigate(screen: Screen) {
        backStack.clear()
        backStack.add(screen.forPush())
    }

    /** 主窗口的 [Screen.Home] 固定在栈底，聊天页压在它上面 */
    val isImMode: Boolean get() = backStack.firstOrNull() == Screen.Home

    /** 栈顶的聊天页；IM 模式宽屏时首页用它高亮右侧正在显示的会话 */
    val currentChat: Screen.Chat? get() = backStack.lastOrNull() as? Screen.Chat

    internal fun isCurrent(screen: Screen): Boolean = backStack.lastOrNull().matchesDestination(screen)

    // 普通跳转请求按路由参数匹配；指定了页面实例时，popUpTo 只匹配该实例。
    private fun NavKey?.matchesDestination(target: Screen): Boolean =
        if (this is Screen.Chat && target is Screen.Chat && target.entryId == null) {
            copy(entryId = null) == target
        } else this == target

    // 已出栈的页面可能仍在退场。即使传回同一个请求对象，重新入栈也要分配独立的键。
    private fun Screen.forPush(): Screen =
        if (this is Screen.Chat) copy(entryId = Uuid.random().toString()) else this

    /** 主窗口只保留 Home 和目标聊天页。通知和子窗口返回都在这里处理。 */
    fun navigateToChat(screen: Screen.Chat) {
        if (childHost != null) return childHost.openChat(screen)
        if (!isImMode) {
            // 旧 saved state 的栈底可能不是 Home。
            backStack.clear()
            backStack.add(Screen.Home)
        }
        // 先退掉聊天之上的页面。回到同一会话时保留原 entry、ViewModel 和草稿。
        while (backStack.size > 2) backStack.removeLastOrNull()
        if (currentChat?.canReuseFor(screen) == true) return

        val entry = screen.forPush()
        if (backStack.size == 1) backStack.add(entry) else backStack[1] = entry
    }

    private fun Screen.Chat.canReuseFor(request: Screen.Chat): Boolean {
        if (id != request.id) return false
        // 通知只携带会话 ID；有新分享内容、定位或助手参数时不能只按 ID 去重。
        val idOnly = request.text == null && request.files.isEmpty() &&
            request.nodeId == null && request.assistantId == null
        return idOnly || copy(entryId = request.entryId) == request
    }

    // 子窗口没有 Home。把请求传回调用方，只有主窗口能切换首页标签或新建会话。
    internal var homeRequest by mutableStateOf<HomeRequest?>(null)
        private set

    internal fun openHome(request: HomeRequest) {
        if (childHost != null) return childHost.openHome(request)
        while (backStack.size > 1) backStack.removeLastOrNull()
        if (backStack.firstOrNull() != Screen.Home) {
            backStack.clear()
            backStack.add(Screen.Home)
        }
        homeRequest = request
    }

    internal fun consumeHomeRequest(): HomeRequest? = homeRequest.also { homeRequest = null }

    /** 侧边栏切设置一级页：直接替换当前一级页并清空下钻栈，返回键关闭设置窗口而不是回到上一标签。 */
    internal fun selectSettingsDestination(target: Screen) {
        val current = backStack.mapNotNull { it as? Screen }
        if (current.size != backStack.size) {
            backStack.clear()
            backStack.add(target)
            return
        }
        val next = settingsSidebarTargetStack(current, target)
        if (next == current) return
        backStack.clear()
        backStack.addAll(next)
    }

    fun popBackStack() {
        onBeforePop()
        if (backStack.size > 1) backStack.removeLastOrNull() else childHost?.close()
    }
}

/**
 * 主窗口恢复旧 saved state 时补回栈底的 [Screen.Home]；其余导航语义不变。
 */
internal fun ensureHomeRoot(stack: MutableList<NavKey>): Boolean {
    if (stack.firstOrNull() == Screen.Home) return false
    stack.add(0, Screen.Home)
    return true
}

/**
 * 侧边栏一级目的地始终各自成栈底；切换即替换，不再保留 Screen.Setting 或旧卡片根。
 * 主窗口的栈底是 Home，切设置一级页时保留它，返回键才能先关设置再回首页。
 */
internal fun settingsSidebarTargetStack(stack: List<Screen>, target: Screen): List<Screen> = when {
    stack.size == 1 && stack.firstOrNull() == target -> stack
    stack.firstOrNull() == Screen.Home && stack.size == 2 && stack.lastOrNull() == target -> stack
    stack.firstOrNull() == Screen.Home -> listOf(Screen.Home, target)
    else -> listOf(target)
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

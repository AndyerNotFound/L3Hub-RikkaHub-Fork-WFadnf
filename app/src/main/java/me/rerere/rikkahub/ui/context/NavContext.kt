package me.rerere.rikkahub.ui.context

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.Screen

enum class HomeRequest { Stats, Conversations, Profile, NewChat }

class Navigator(
    private val backStack: MutableList<NavKey>,
    private val childHost: ChildHost? = null,
) {
    /** 独立窗口只持有自己的下钻栈。聊天窗口的首页保留在上一个 Activity。 */
    interface ChildHost {
        val root: Screen?
        val isSettingsWindow: Boolean get() = false
        fun openHome(request: HomeRequest)
        fun close()
        fun openChat(chat: Screen.Chat)
    }

    private val chatWindow = childHost?.root is Screen.Chat

    /** 设置专页也可由快捷入口直达。共用页面则只在设置首页下钻或卡片窗口内换肤。 */
    internal fun isSettingsSubpage(screen: Screen): Boolean = when (screen) {
        Screen.SettingPreferences, Screen.SettingPreferencesGeneral, Screen.SettingPreferencesTheme,
        Screen.SettingPreferencesUI, Screen.SettingPreferencesNotification, Screen.SettingPreferencesNetwork,
        Screen.SettingPalette, Screen.SettingTheme, Screen.SettingModels,
        Screen.SettingProvider, is Screen.SettingProviderDetail, Screen.SettingSearch, is Screen.SettingSearchDetail,
        Screen.SettingSpeech, Screen.SettingMedia, is Screen.SettingMediaProviderDetail,
        Screen.SettingMcp, is Screen.SettingMcpDetail, Screen.ToolOverrides, Screen.SettingWeb,
        Screen.SettingFiles, Screen.SettingAbout, Screen.SettingDonate -> true

        Screen.Assistant, is Screen.AssistantDetail, is Screen.AssistantBasic, is Screen.AssistantPrompt,
        is Screen.AssistantMemory, is Screen.MemoryFile, is Screen.AssistantRequest, is Screen.AssistantHeartbeat,
        is Screen.AssistantMcp, is Screen.AssistantLocalTool, is Screen.AssistantInjections,
        Screen.Extensions, Screen.QuickMessages, Screen.Prompts, Screen.Skills, is Screen.SkillDetail,
        Screen.Workspaces, is Screen.WorkspaceDetail, is Screen.WorkspaceSshEditor,
        is Screen.WorkspaceFileEditor, Screen.Backup, Screen.Log, Screen.QuickStart, Screen.Debug ->
            childHost?.isSettingsWindow == true || Screen.Setting in backStack

        else -> false
    }

    fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit = {}) {
        val options = NavigateOptionsBuilder().apply(builder)

        options.popUpToScreen?.let { target ->
            val targetIndex = backStack.indexOfLast { it == target }
            if (targetIndex != -1) {
                val removeFromIndex = if (options.popUpToInclusive) targetIndex else targetIndex + 1
                repeat(backStack.size - removeFromIndex) {
                    backStack.removeLastOrNull()
                }
            }
        }

        if (options.launchSingleTop && backStack.lastOrNull() == screen) {
            return
        }

        backStack.add(screen)
    }

    fun clearAndNavigate(screen: Screen) {
        backStack.clear()
        backStack.add(screen)
    }

    /** [Screen.Home] 固定在栈底，聊天页压在它上面；独立聊天窗口只有自己的下钻栈 */
    val isImMode: Boolean get() = chatWindow || backStack.firstOrNull() == Screen.Home

    /** 栈顶的聊天页；IM 模式宽屏时首页用它高亮右侧正在显示的会话 */
    val currentChat: Screen.Chat? get() = backStack.lastOrNull() as? Screen.Chat

    internal fun isCurrent(screen: Screen): Boolean = backStack.lastOrNull() == screen

    /** 打开聊天页：只保留栈底的 Home */
    fun navigateToChat(screen: Screen.Chat) {
        if (childHost != null) return childHost.openChat(screen)
        // 不 clear 再加回 Home，避免 Home 的 entry 被当成出栈而丢掉状态
        while (backStack.size > 1) backStack.removeLastOrNull()
        backStack.add(screen)
    }

    // 子窗口没有 Home。把请求传回调用方，只有主窗口能切换首页标签或新建会话。
    internal var homeRequest by mutableStateOf<HomeRequest?>(null)
        private set

    internal fun openHome(request: HomeRequest) {
        if (childHost != null) return childHost.openHome(request)
        if (backStack.firstOrNull() != Screen.Home) return
        while (backStack.size > 1) backStack.removeLastOrNull()
        homeRequest = request
    }

    internal fun consumeHomeRequest(): HomeRequest? = homeRequest.also { homeRequest = null }

    /** 侧边栏切设置一级页：回到设置首页，再压入目标页，不在一级页之间无限叠栈。 */
    internal fun selectSettingsDestination(target: Screen) {
        val current = backStack.mapNotNull { it as? Screen }
        if (current.size != backStack.size) return
        val next = settingsSidebarTargetStack(current, target)
        if (next == current) return
        backStack.clear()
        backStack.addAll(next)
    }

    fun popBackStack() {
        if (backStack.size > 1) backStack.removeLastOrNull() else childHost?.close()
    }
}

/**
 * 计算侧边栏切换后的栈：
 * - 栈里有 Screen.Setting：收掉它上面的页面；选概览就停在 Setting，否则压入目标页。
 * - 卡片直达窗口（栈里没有 Screen.Setting）：保留窗口根卡片，上面只压当前选中的一页。
 */
internal fun settingsSidebarTargetStack(stack: List<Screen>, target: Screen): List<Screen> {
    val settingIndex = stack.indexOfLast { it == Screen.Setting }
    if (settingIndex >= 0) {
        val prefix = stack.subList(0, settingIndex + 1)
        return if (target == Screen.Setting) prefix.toList() else prefix + target
    }
    val root = stack.firstOrNull() ?: return listOf(target)
    return if (target == root) listOf(root) else listOf(root, target)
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

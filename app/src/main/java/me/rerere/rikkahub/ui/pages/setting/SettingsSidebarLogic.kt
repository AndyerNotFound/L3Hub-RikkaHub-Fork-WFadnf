package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.Screen

internal const val SETTINGS_DOCUMENTATION_KEY = "documentation"
internal const val SETTINGS_SHARE_KEY = "share"

private fun settingsEntryForSubpage(screen: Screen): SettingsEntry? = when (screen) {
    Screen.SettingPreferencesGeneral,
    Screen.SettingPreferencesTheme,
    Screen.SettingPreferencesNotification,
    Screen.SettingPreferencesUI,
    Screen.SettingPreferencesNetwork,
    Screen.SettingTheme,
    Screen.SettingPalette,
    -> SettingsEntry.Preferences

    is Screen.SettingProviderDetail -> SettingsEntry.Providers
    is Screen.SettingSearchDetail -> SettingsEntry.Search
    is Screen.SettingMediaProviderDetail -> SettingsEntry.Media
    is Screen.SettingMcpDetail -> SettingsEntry.Mcp

    Screen.Assistant,
    is Screen.MemoryFile,
    -> SettingsEntry.Assistants

    else -> if (isAssistantSettingsEditor(screen)) SettingsEntry.Assistants else null
}

/** 仅实际承载八个表单的路由提供分类菜单；管理列表和记忆文件仍走各自的导航。 */
internal fun isAssistantSettingsEditor(screen: Screen?): Boolean = when (screen) {
    is Screen.AssistantSettings,
    is Screen.AssistantDetail,
    is Screen.AssistantBasic,
    is Screen.AssistantPrompt,
    is Screen.AssistantMemory,
    is Screen.AssistantRequest,
    is Screen.AssistantHeartbeat,
    is Screen.AssistantMcp,
    is Screen.AssistantLocalTool,
    is Screen.AssistantInjections,
    -> true
    else -> false
}

/** 旧版 saved state 可能仍带 Screen.Setting；归到默认设置页，不再生成概览高亮。 */
private fun legacySettingScreenKey(screen: Screen): String? =
    if (screen == Screen.Setting) SettingsEntry.Preferences.name else null

/** 返回当前 Screen 对应的侧边栏行 key（SettingsEntry.name / 动作 key），非设置体系返回 null。 */
internal fun settingsSidebarKeyForScreen(screen: Screen): String? {
    legacySettingScreenKey(screen)?.let { return it }
    SettingsEntry.entries.firstOrNull { it.screen == screen }?.let { return it.name }
    return settingsEntryForSubpage(screen)?.name
}

/** 从栈顶往下找最近的设置入口，深层未单独映射的子页继承父入口高亮与侧边栏。 */
internal fun activeSettingsSidebarKey(stack: List<Screen>): String? =
    stack.asReversed().firstNotNullOfOrNull { settingsSidebarKeyForScreen(it) }

/**
 * 设置窗口中的设置页（包括更深一级的下钻页）始终保留侧边栏；统计、聊天等非设置页不显示。
 * 非设置窗口只保留兼容旧栈 Screen.Setting 的行为。
 */
internal fun shouldShowSettingsSidebar(stack: List<Screen>, isSettingsWindow: Boolean): Boolean {
    val top = stack.lastOrNull() ?: return false
    if (top == Screen.Stats || top == Screen.Home || top is Screen.Chat || top is Screen.ShareHandler) return false
    if (activeSettingsSidebarKey(stack) == null) return false
    return isSettingsWindow || stack.any { it == Screen.Setting }
}

/** 设置窗口打开时的默认页：侧边栏第一个实际页面，不再经过设置首页。 */
internal val SETTINGS_DEFAULT_SCREEN: Screen = requireNotNull(SettingsEntry.Preferences.screen)

/** 侧边栏固定行；列表与选中胶囊共用同一份高度和间距。 */
internal data class SettingsRailRowSpec(
    val key: String,
    val heightDp: Int,
)

internal const val SETTINGS_RAIL_ITEM_HEIGHT_DP = 44
internal const val SETTINGS_RAIL_ITEM_SPACING_DP = 2
internal const val SETTINGS_RAIL_LIST_TOP_PADDING_DP = 4

internal fun settingsRailRowSpecs(): List<SettingsRailRowSpec> = buildList {
    SettingsEntry.entries.forEach { entry ->
        if (entry.screen != null) add(SettingsRailRowSpec(entry.name, SETTINGS_RAIL_ITEM_HEIGHT_DP))
    }
    add(SettingsRailRowSpec(SETTINGS_DOCUMENTATION_KEY, SETTINGS_RAIL_ITEM_HEIGHT_DP))
    add(SettingsRailRowSpec(SETTINGS_SHARE_KEY, SETTINGS_RAIL_ITEM_HEIGHT_DP))
}

private val settingsSidebarKeys: List<String> = settingsRailRowSpecs().map { it.key }

internal fun isSettingsSidebarDestination(screen: Screen): Boolean =
    SettingsEntry.entries.any { it.screen != null && it.screen == screen }

internal fun settingsSidebarDestinationIndex(screen: Screen?): Int? {
    if (screen == null) return null
    val key = settingsSidebarKeyForScreen(screen) ?: return null
    return settingsSidebarKeys.indexOf(key).takeIf { it >= 0 }
}

/** OpenAGW 推页方向：沿侧边栏往下切返回 true（向上推），往上切或同组返回 false。 */
internal fun settingsSidebarSwitchForward(current: Screen?, target: Screen): Boolean? {
    val from = settingsSidebarDestinationIndex(current) ?: return null
    val to = settingsSidebarDestinationIndex(target) ?: return null
    return to >= from
}

/** 滑动高亮胶囊的目标 Y（dp），包含列表顶部留白与固定行距。 */
internal fun sidebarGliderOffsetDp(
    specs: List<SettingsRailRowSpec>,
    selectedKey: String?,
): Float? {
    val index = specs.indexOfFirst { it.key == selectedKey }
    if (index < 0) return null
    val rowsHeight = specs.take(index).sumOf { it.heightDp }
    return (SETTINGS_RAIL_LIST_TOP_PADDING_DP + rowsHeight + index * SETTINGS_RAIL_ITEM_SPACING_DP).toFloat()
}

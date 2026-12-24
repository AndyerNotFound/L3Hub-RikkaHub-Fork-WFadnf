package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.Screen

internal const val SETTINGS_OVERVIEW_KEY = "overview"
internal const val SETTINGS_DOCUMENTATION_KEY = "documentation"
internal const val SETTINGS_SHARE_KEY = "share"
internal const val SETTINGS_SIDEBAR_EXPANDED_KEY = "settings_sidebar_expanded"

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

    is Screen.AssistantDetail,
    is Screen.AssistantBasic,
    is Screen.AssistantPrompt,
    is Screen.AssistantMemory,
    is Screen.MemoryFile,
    is Screen.AssistantRequest,
    is Screen.AssistantHeartbeat,
    is Screen.AssistantMcp,
    is Screen.AssistantLocalTool,
    is Screen.AssistantInjections,
    -> SettingsEntry.Assistants

    else -> null
}

/** 返回当前 Screen 对应的侧边栏行 key（概览 / SettingsEntry.name），非设置体系返回 null。 */
internal fun settingsSidebarKeyForScreen(screen: Screen): String? {
    if (screen == Screen.Setting) return SETTINGS_OVERVIEW_KEY
    SettingsEntry.entries.firstOrNull { it.screen == screen }?.let { return it.name }
    return settingsEntryForSubpage(screen)?.name
}

/** 从栈顶往下找最近的设置入口，深层未单独映射的子页也能继承父入口高亮。 */
internal fun activeSettingsSidebarKey(stack: List<Screen>): String? =
    stack.asReversed().firstNotNullOfOrNull { settingsSidebarKeyForScreen(it) }

/**
 * 侧边栏只在设置体系里出现：设置首页本身、设置窗口里的设置入口页，或栈里带着 Screen.Setting 的下钻页。
 * 从 FAB 直达的独立工具窗口（没有 Setting、也不是设置窗口根）和统计页不塞侧边栏。
 */
internal fun shouldShowSettingsSidebar(stack: List<Screen>, isSettingsWindow: Boolean): Boolean {
    val top = stack.lastOrNull() ?: return false
    val topIsSettings = settingsSidebarKeyForScreen(top) != null
    return topIsSettings && (isSettingsWindow || Screen.Setting in stack)
}

/** 侧边栏的一行：key 为 null 表示分组小标题（仅展开时插入）。 */
internal data class SettingsRailRowSpec(
    val key: String?,
    val heightDp: Int,
    val section: SettingsSection? = null,
)

internal const val SETTINGS_RAIL_ITEM_HEIGHT_DP = 44
internal const val SETTINGS_RAIL_HEADER_HEIGHT_DP = 28
internal const val SETTINGS_RAIL_LIST_TOP_PADDING_DP = 4

internal fun settingsRailRowSpecs(expanded: Boolean): List<SettingsRailRowSpec> = buildList {
    add(SettingsRailRowSpec(SETTINGS_OVERVIEW_KEY, SETTINGS_RAIL_ITEM_HEIGHT_DP))
    SettingsSection.entries.forEach { section ->
        val entries = SettingsEntry.entries.filter { it.section == section && it.screen != null }
        if (entries.isEmpty()) return@forEach
        if (expanded) add(SettingsRailRowSpec(null, SETTINGS_RAIL_HEADER_HEIGHT_DP, section = section))
        entries.forEach { entry ->
            add(SettingsRailRowSpec(entry.name, SETTINGS_RAIL_ITEM_HEIGHT_DP))
        }
    }
    add(SettingsRailRowSpec(SETTINGS_DOCUMENTATION_KEY, SETTINGS_RAIL_ITEM_HEIGHT_DP))
    add(SettingsRailRowSpec(SETTINGS_SHARE_KEY, SETTINGS_RAIL_ITEM_HEIGHT_DP))
}

/** 滑动高亮胶囊的目标 Y（dp），包含列表顶部留白；选中项不在当前列表时返回 null 隐藏胶囊。 */
internal fun sidebarGliderOffsetDp(
    specs: List<SettingsRailRowSpec>,
    selectedKey: String?,
): Float? {
    val index = specs.indexOfFirst { it.key != null && it.key == selectedKey }
    if (index < 0) return null
    return SETTINGS_RAIL_LIST_TOP_PADDING_DP + specs.take(index).sumOf { it.heightDp }.toFloat()
}

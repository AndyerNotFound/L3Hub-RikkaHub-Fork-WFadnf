package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.Bookshelf01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Clapping01
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.GlobalSearch
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.ImageUpload
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Megaphone01
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen

internal enum class SettingsSection(@StringRes val title: Int) {
    General(R.string.setting_page_general_settings),
    Models(R.string.setting_page_model_and_services),
    Data(R.string.setting_page_data_settings),
    About(R.string.setting_page_about),
}

/** 设置功能入口。带 screen 的入口按声明顺序进入侧边栏，无 screen 的入口仅作兼容保留。 */
internal enum class SettingsEntry(
    val section: SettingsSection,
    @StringRes val title: Int,
    @StringRes val description: Int? = null,
    val icon: ImageVector? = null,
    val screen: Screen? = null,
) {
    Appearance(SettingsSection.General, R.string.setting_page_color_mode),
    Preferences(
        SettingsSection.General, R.string.setting_page_preferences, R.string.setting_page_preferences_desc,
        HugeIcons.Settings03, Screen.SettingPreferences,
    ),
    Assistants(
        SettingsSection.General, R.string.setting_page_assistant, R.string.setting_page_assistant_desc,
        HugeIcons.LookTop, Screen.Assistant,
    ),
    Extensions(
        SettingsSection.General, R.string.setting_page_extensions, R.string.setting_page_extensions_desc,
        HugeIcons.Package, Screen.Extensions,
    ),
    DefaultModels(
        SettingsSection.Models, R.string.setting_page_default_model, R.string.setting_page_default_model_desc,
        HugeIcons.AiMagic, Screen.SettingModels,
    ),
    Providers(
        SettingsSection.Models, R.string.setting_page_providers, R.string.setting_page_providers_desc,
        HugeIcons.Brain02, Screen.SettingProvider,
    ),
    Search(
        SettingsSection.Models, R.string.setting_page_search_service, R.string.setting_page_search_service_desc,
        HugeIcons.GlobalSearch, Screen.SettingSearch,
    ),
    Speech(
        SettingsSection.Models, R.string.setting_page_tts_service, R.string.setting_page_tts_service_desc,
        HugeIcons.Megaphone01, Screen.SettingSpeech,
    ),
    Media(
        SettingsSection.Models, R.string.setting_page_media, R.string.setting_page_media_desc,
        HugeIcons.Image02, Screen.SettingMedia,
    ),
    Mcp(
        SettingsSection.Models, R.string.setting_page_mcp, R.string.setting_page_mcp_desc,
        HugeIcons.McpServer, Screen.SettingMcp,
    ),
    Tools(
        SettingsSection.Models, R.string.setting_page_tool_override, R.string.setting_page_tool_override_desc,
        HugeIcons.Tools, Screen.ToolOverrides,
    ),
    Web(
        SettingsSection.Models, R.string.setting_page_web_server, R.string.setting_page_web_server_desc,
        HugeIcons.ServerStack01, Screen.SettingWeb,
    ),
    Backup(
        SettingsSection.Data, R.string.setting_page_data_backup, R.string.setting_page_data_backup_desc,
        HugeIcons.Database02, Screen.Backup,
    ),
    Files(
        SettingsSection.Data, R.string.setting_page_chat_storage, R.string.setting_page_chat_storage_desc,
        HugeIcons.ImageUpload, Screen.SettingFiles,
    ),
    About(
        SettingsSection.About, R.string.setting_page_about, R.string.setting_page_about_desc,
        HugeIcons.Clapping01, Screen.SettingAbout,
    ),
    QuickStart(
        SettingsSection.About, R.string.setting_page_quick_start, R.string.setting_page_quick_start_desc,
        HugeIcons.Rocket01, Screen.QuickStart,
    ),
    Documentation(
        SettingsSection.About, R.string.setting_page_documentation, R.string.setting_page_documentation_desc,
        HugeIcons.Book01,
    ),
    Logs(
        SettingsSection.About, R.string.setting_page_request_logs, R.string.setting_page_request_logs_desc,
        HugeIcons.Bookshelf01, Screen.Log,
    ),
    Donate(
        SettingsSection.About, R.string.setting_page_donate, R.string.setting_page_donate_desc,
        HugeIcons.InLove, Screen.SettingDonate,
    ),
    Share(
        SettingsSection.About, R.string.setting_page_share, R.string.setting_page_share_desc,
        HugeIcons.Share04,
    );

    val transitionName: String get() = "settings:$name"
}

internal val settingsSections = SettingsEntry.entries.groupBy { it.section }

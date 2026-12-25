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

internal enum class SettingsSection {
    General, Models, Data, About
}

/** 设置功能入口。带 screen 的入口按声明顺序进入侧边栏，无 screen 的入口仅作兼容保留。 */
internal enum class SettingsEntry(
    @StringRes val title: Int,
    val icon: ImageVector? = null,
    val screen: Screen? = null,
) {
    Appearance(R.string.setting_page_color_mode),
    Preferences(R.string.setting_page_preferences, HugeIcons.Settings03, Screen.SettingPreferences),
    Assistants(R.string.setting_page_assistant, HugeIcons.LookTop, Screen.Assistant),
    Extensions(R.string.setting_page_extensions, HugeIcons.Package, Screen.Extensions),
    DefaultModels(R.string.setting_page_default_model, HugeIcons.AiMagic, Screen.SettingModels),
    Providers(R.string.setting_page_providers, HugeIcons.Brain02, Screen.SettingProvider),
    Search(R.string.setting_page_search_service, HugeIcons.GlobalSearch, Screen.SettingSearch),
    Speech(R.string.setting_page_tts_service, HugeIcons.Megaphone01, Screen.SettingSpeech),
    Media(R.string.setting_page_media, HugeIcons.Image02, Screen.SettingMedia),
    Mcp(R.string.setting_page_mcp, HugeIcons.McpServer, Screen.SettingMcp),
    Tools(R.string.setting_page_tool_override, HugeIcons.Tools, Screen.ToolOverrides),
    Web(R.string.setting_page_web_server, HugeIcons.ServerStack01, Screen.SettingWeb),
    Backup(R.string.setting_page_data_backup, HugeIcons.Database02, Screen.Backup),
    Files(R.string.setting_page_chat_storage, HugeIcons.ImageUpload, Screen.SettingFiles),
    About(R.string.setting_page_about, HugeIcons.Clapping01, Screen.SettingAbout),
    QuickStart(R.string.setting_page_quick_start, HugeIcons.Rocket01, Screen.QuickStart),
    Documentation(R.string.setting_page_documentation, HugeIcons.Book01),
    Logs(R.string.setting_page_request_logs, HugeIcons.Bookshelf01, Screen.Log),
    Donate(R.string.setting_page_donate, HugeIcons.InLove, Screen.SettingDonate),
    Share(R.string.setting_page_share, HugeIcons.Share04);

    val transitionName: String get() = "settings:$name"
}

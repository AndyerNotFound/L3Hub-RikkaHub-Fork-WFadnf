package me.rerere.rikkahub.ui.navigation

import androidx.compose.runtime.Composable
import androidx.core.net.toUri
import kotlin.uuid.Uuid
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.pages.assistant.AssistantPage
import me.rerere.rikkahub.ui.pages.assistant.detail.AssistantSettingsPage
import me.rerere.rikkahub.ui.pages.assistant.detail.AssistantSettingsTab
import me.rerere.rikkahub.ui.pages.backup.BackupPage
import me.rerere.rikkahub.ui.pages.chat.ChatPage
import me.rerere.rikkahub.ui.pages.debug.DebugPage
import me.rerere.rikkahub.ui.pages.extensions.ExtensionsPage
import me.rerere.rikkahub.ui.pages.extensions.PromptPage
import me.rerere.rikkahub.ui.pages.extensions.QuickMessagesPage
import me.rerere.rikkahub.ui.pages.extensions.skills.SkillDetailPage
import me.rerere.rikkahub.ui.pages.extensions.skills.SkillsPage
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceDetailPage
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceFileEditorPage
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspacePage
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceSshEditorPage
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceSandboxEditorPage
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceTerminalPage
import me.rerere.rikkahub.ui.pages.favorite.FavoritePage
import me.rerere.rikkahub.ui.pages.history.HistoryPage
import me.rerere.rikkahub.ui.pages.home.HomePage
import me.rerere.rikkahub.ui.pages.home.ProfilePage
import me.rerere.rikkahub.ui.pages.imggen.LegacyImageHistoryPage
import me.rerere.rikkahub.ui.pages.log.LogPage
import me.rerere.rikkahub.ui.pages.mediacreation.MediaCreationPage
import me.rerere.rikkahub.ui.pages.mediacreation.MediaCreationSessionsPage
import me.rerere.rikkahub.ui.pages.memory.MemoryFilePage
import me.rerere.rikkahub.ui.pages.quickstart.QuickStartPage
import me.rerere.rikkahub.ui.pages.search.SearchPage
import me.rerere.rikkahub.ui.pages.setting.SettingAboutPage
import me.rerere.rikkahub.ui.pages.setting.SettingDonatePage
import me.rerere.rikkahub.ui.pages.setting.SettingFilesPage
import me.rerere.rikkahub.ui.pages.setting.SettingMcpDetailPage
import me.rerere.rikkahub.ui.pages.setting.SettingMcpPage
import me.rerere.rikkahub.ui.pages.setting.SettingMediaPage
import me.rerere.rikkahub.ui.pages.setting.SettingMediaProviderDetailPage
import me.rerere.rikkahub.ui.pages.setting.SettingModelPage
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_DEFAULT_SCREEN
import me.rerere.rikkahub.ui.pages.setting.SettingPalettePage
import me.rerere.rikkahub.ui.pages.setting.SettingPreferencesGeneralPage
import me.rerere.rikkahub.ui.pages.setting.SettingPreferencesNetworkPage
import me.rerere.rikkahub.ui.pages.setting.SettingPreferencesNotificationPage
import me.rerere.rikkahub.ui.pages.setting.SettingPreferencesPage
import me.rerere.rikkahub.ui.pages.setting.SettingPreferencesThemePage
import me.rerere.rikkahub.ui.pages.setting.SettingPreferencesUIPage
import me.rerere.rikkahub.ui.pages.setting.SettingProviderDetailPage
import me.rerere.rikkahub.ui.pages.setting.SettingProviderPage
import me.rerere.rikkahub.ui.pages.setting.SettingSearchDetailPage
import me.rerere.rikkahub.ui.pages.setting.SettingSearchPage
import me.rerere.rikkahub.ui.pages.setting.SettingSpeechPage
import me.rerere.rikkahub.ui.pages.setting.SettingThemePage
import me.rerere.rikkahub.ui.pages.setting.SettingToolOverridePage
import me.rerere.rikkahub.ui.pages.setting.SettingWebPage
import me.rerere.rikkahub.ui.pages.share.handler.ShareHandlerPage
import me.rerere.rikkahub.ui.pages.stats.StatsPage
import me.rerere.rikkahub.ui.pages.translator.TranslatorPage
import me.rerere.rikkahub.ui.pages.webview.WebViewPage
import me.rerere.workspace.WorkspaceStorageArea

/**
 * 路由 → 页面的分发清单。
 * 页面转场统一由 `ui/navigation/StackHost.kt` 的 fade + slide + scale 承担，
 * 这里不再有页面级容器变换包装。
 */
@Composable
fun ScreenContent(screen: Screen) {
    when (screen) {
        Screen.Home -> HomePage()
        Screen.Profile -> ProfilePage()
        is Screen.Chat -> ChatPage(
            id = Uuid.parse(screen.id),
            text = screen.text,
            files = screen.files.map { it.toUri() },
            nodeId = screen.nodeId?.let { Uuid.parse(it) },
            assistantId = screen.assistantId?.let { Uuid.parse(it) },
        )

        is Screen.ShareHandler -> {
            ShareHandlerPage(
                text = screen.text,
                image = screen.streamUri,
            )
        }

        Screen.History -> { HistoryPage() }
        Screen.Favorite -> { FavoritePage() }
        Screen.Assistant -> { AssistantPage() }

        is Screen.AssistantSettings -> { AssistantSettingsPage(id = screen.id) }

        // 旧 saved state 里的详情首页与各子页路由统一落到带分类标签的助手设置页。
        is Screen.AssistantDetail -> { AssistantSettingsPage(id = screen.id) }
        is Screen.AssistantBasic -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.BASIC.ordinal) }
        is Screen.AssistantPrompt -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.PROMPT.ordinal) }

        is Screen.MemoryFile -> {
            MemoryFilePage(memoryId = screen.memoryId, path = screen.path)
        }

        is Screen.AssistantMemory -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.MEMORY.ordinal) }
        is Screen.AssistantRequest -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.REQUEST.ordinal) }
        is Screen.AssistantHeartbeat -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.HEARTBEAT.ordinal) }
        is Screen.AssistantMcp -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.MCP.ordinal) }
        is Screen.AssistantLocalTool -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.LOCAL_TOOL.ordinal) }
        is Screen.AssistantInjections -> { AssistantSettingsPage(id = screen.id, initialTab = AssistantSettingsTab.EXTENSIONS.ordinal) }

        Screen.Translator -> { TranslatorPage() }
        // 兼容旧 saved state：旧设置首页路由直接渲染默认侧边栏页面，不再提供概览页。
        Screen.Setting -> ScreenContent(SETTINGS_DEFAULT_SCREEN)

        Screen.Backup -> { BackupPage() }
        Screen.ImageGen -> { LegacyImageHistoryPage() }
        Screen.MediaCreationSessions -> { MediaCreationSessionsPage() }

        is Screen.MediaCreation -> MediaCreationPage(screen.id)

        is Screen.WebView -> { WebViewPage(screen.url, screen.contentId, screen.offlineMessagePreview) }

        Screen.SettingTheme -> { SettingThemePage() }
        Screen.SettingPalette -> { SettingPalettePage() }
        Screen.SettingPreferences -> { SettingPreferencesPage() }
        Screen.SettingPreferencesTheme -> { SettingPreferencesThemePage() }
        Screen.SettingPreferencesNotification -> { SettingPreferencesNotificationPage() }
        Screen.SettingPreferencesGeneral -> { SettingPreferencesGeneralPage() }
        Screen.SettingPreferencesUI -> { SettingPreferencesUIPage() }
        Screen.SettingPreferencesNetwork -> { SettingPreferencesNetworkPage() }

        Screen.SettingProvider -> { SettingProviderPage() }
        is Screen.SettingProviderDetail -> {
            SettingProviderDetailPage(id = Uuid.parse(screen.providerId))
        }

        Screen.SettingModels -> { SettingModelPage() }

        Screen.SettingAbout -> { SettingAboutPage() }
        Screen.SettingSearch -> { SettingSearchPage() }
        is Screen.SettingSearchDetail -> {
            SettingSearchDetailPage(Uuid.parse(screen.serviceId))
        }

        Screen.SettingSpeech -> { SettingSpeechPage() }
        Screen.SettingMedia -> { SettingMediaPage() }
        is Screen.SettingMediaProviderDetail -> {
            SettingMediaProviderDetailPage(id = Uuid.parse(screen.providerId))
        }

        Screen.SettingMcp -> { SettingMcpPage() }
        Screen.ToolOverrides -> { SettingToolOverridePage() }
        is Screen.SettingMcpDetail -> {
            SettingMcpDetailPage(id = Uuid.parse(screen.serverId))
        }

        Screen.SettingDonate -> { SettingDonatePage() }
        Screen.QuickStart -> { QuickStartPage() }
        Screen.SettingFiles -> { SettingFilesPage() }
        Screen.SettingWeb -> { SettingWebPage() }
        Screen.Debug -> { DebugPage() }
        Screen.Log -> { LogPage() }

        Screen.Extensions -> { ExtensionsPage() }
        Screen.QuickMessages -> { QuickMessagesPage() }
        Screen.Prompts -> { PromptPage() }
        Screen.Skills -> { SkillsPage() }

        Screen.Workspaces -> { WorkspacePage() }
        is Screen.WorkspaceDetail -> { WorkspaceDetailPage(screen.id, screen.cwd) }
        is Screen.WorkspaceTerminal -> { WorkspaceTerminalPage(screen.id) }
        is Screen.WorkspaceSshEditor -> { WorkspaceSshEditorPage(screen.id) }
        is Screen.WorkspaceSandboxEditor -> { WorkspaceSandboxEditorPage(screen.id) }
        is Screen.WorkspaceFileEditor -> {
            WorkspaceFileEditorPage(
                id = screen.id,
                area = WorkspaceStorageArea.valueOf(screen.area),
                path = screen.path,
            )
        }

        is Screen.SkillDetail -> { SkillDetailPage(skillName = screen.skillName) }

        Screen.MessageSearch -> { SearchPage() }
        Screen.Stats -> { StatsPage() }
    }.let { /* when 对 sealed interface 必须穷尽，漏了分支这里编译不过 */ }
}

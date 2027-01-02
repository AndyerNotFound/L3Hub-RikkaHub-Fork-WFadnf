package me.rerere.rikkahub.data.datastore

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlin.uuid.Uuid
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ChatGPTRegistration
import me.rerere.ai.provider.ProviderSetting
import me.rerere.asr.ASRProviderSetting
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.ExecutionPermission
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.model.ToolOverride
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.ui.theme.CustomTheme
import me.rerere.rikkahub.ui.theme.PaletteColors
import me.rerere.rikkahub.ui.theme.PaletteSetting
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import me.rerere.tts.provider.TTSProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsFieldsTest {
    @Test
    fun `provider avatars belong to ids and reset or delete without changing other providers`() {
        val first = ProviderSetting.OpenAI()
        val second = ProviderSetting.OpenAI()
        val image = Avatar.Image("https://example.com/avatar.png")
        val video = Avatar.Video("file:///upload/avatar.mp4")
        val settings = Settings(providers = listOf(first, second))
            .withProviderAvatar(first.id, image)
            .withProviderAvatar(second.id, video)
        val reset = settings.withProviderAvatar(first.id, Avatar.Dummy)
        assertEquals(mapOf(second.id.toString() to video), reset.providerAvatars)
        assertEquals(emptyMap<String, Avatar>(), reset.removeProvider(second.id).providerAvatars)
        val incoming = settings.withProviderAvatar(second.id, image)
        assertEquals(settings.providerAvatars, reset.mergedWith(incoming).providerAvatars)
        assertEquals(settings.providers, reset.providers)
    }

    @Test
    fun `send quality defaults to 85 and preserves lossless zero`() {
        assertEquals(85, emptyPreferences().toSettings().imageSendQuality)
        for (value in listOf(-1, 0, 1, 85, 100, 101)) {
            val preferences = mutablePreferencesOf(SettingsStore.IMAGE_SEND_QUALITY to value)
            assertEquals(value.coerceIn(0, 100), preferences.toSettings().imageSendQuality)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `every settings property has exactly one field`() {
        val properties = Settings.serializer().descriptor.elementNames.sorted()

        assertEquals(properties, SETTINGS_FIELDS.map { it.property.name }.sorted())
    }

    @Test
    fun `settings survive a round trip through preferences`() {
        // 样本里和默认值相同的字段测不出读写是否对得上
        val defaults = emptyPreferences().toSettings()
        assertEquals(
            emptyList<String>(),
            SETTINGS_FIELDS.filterNot { it.changed(defaults, SAMPLE) }.map { it.property.name },
        )

        val preferences = mutablePreferencesOf().apply { putSettings(SAMPLE) }

        assertEquals(SAMPLE, preferences.toSettings())
    }

    // 这里的 key 名和取值就是用户盘上的格式，改动它们等于丢掉已有的设置
    @Test
    fun `stored format stays compatible with existing data`() {
        val stored = mutablePreferencesOf().apply { putSettings(SAMPLE) }.asMap().mapKeys { it.key.name }

        assertEquals(STORED_KEYS, stored.keys)
        assertEquals(false, stored["dynamic_color"])
        assertEquals(9090, stored["web_server_port"])
        assertEquals(1.5f, stored["default_tts_playback_speed"])
        assertEquals("title", stored["title_prompt"])
        assertEquals("00000000-0000-0000-0000-000000000001", stored["chat_model"])
        assertEquals("LOW", stored["fast_model_reasoning_level"])
        assertEquals("""[{"id":"00000000-0000-0000-0000-000000000007","name":"tag"}]""", stored["assistant_tags"])
        assertEquals("""{"resultSize":3}""", stored["search_common"])
        assertEquals(
            """[{"name":"clipboard_tool","description":"overridden description","instructions":"overridden instructions","parameters":"{\"type\":\"object\",\"properties\":{}}"}]""",
            stored["tool_overrides"],
        )
    }

    @Test
    fun `old assistants keep their data when workspace permissions are migrated`() {
        val assistantsJson = """
            [
                {"id":"00000000-0000-0000-0000-000000000001","name":"Legacy write","executionPermission":"READ_WRITE","planMode":false},
                {"id":"00000000-0000-0000-0000-000000000002","name":"Legacy plan","executionPermission":"FULL","planMode":true}
            ]
        """.trimIndent()
        val preferences = mutablePreferencesOf(SettingsStore.ASSISTANTS to assistantsJson)

        val settings = preferences.toSettings()
        assertEquals(listOf(id(1), id(2)), settings.assistants.map { it.id })
        assertEquals(listOf("Legacy write", "Legacy plan"), settings.assistants.map { it.name })
        assertEquals(
            listOf(ExecutionPermission.APPROVAL, ExecutionPermission.READ_ONLY),
            settings.assistants.map { it.executionPermission },
        )

        preferences.putSettings(settings)
        val stored = preferences[SettingsStore.ASSISTANTS].orEmpty()
        assertFalse(stored.contains("READ_WRITE"))
        assertFalse(stored.contains("planMode"))
        assertEquals(settings.assistants, preferences.toSettings().assistants)
    }

    @Test
    fun `retired motion blur does not reset other display preferences`() {
        val prefs = mutablePreferencesOf(
            SettingsStore.DISPLAY_SETTING to """{"motionBlur":{"enabled":true,"radius":8},"userNickname":"L3"}""",
        )
        val settings = prefs.toSettings()
        assertEquals("L3", settings.displaySetting.userNickname)
        prefs.putSettings(settings)
        assertFalse(prefs[SettingsStore.DISPLAY_SETTING].orEmpty().contains("motionBlur"))
        assertEquals("L3", prefs.toSettings().displaySetting.userNickname)
    }

    @Test
    fun `retired display fields import and drop without resetting other display settings`() {
        val prefs = mutablePreferencesOf(
            SettingsStore.DISPLAY_SETTING to """{
                "switchType":"PIXEL","sliderType":"FANCY",
                "updateCheckDisabledUntilEpochMillis":123456789,
                "userNickname":"legacy","displayMode":"LANDSCAPE",
                "cornerStyle":"CUT","cornerScale":1.25,
                "cornerAnimThrottle":64,"hapticsStrength":"STRONG","buttonShadow":true
            }""",
        )
        val display = prefs.toSettings().displaySetting
        assertEquals("legacy", display.userNickname)

        prefs[SettingsStore.DISPLAY_SETTING] = JsonInstant.encodeToString(display)
        val stored = prefs[SettingsStore.DISPLAY_SETTING].orEmpty()
        for (retired in listOf("switchType", "sliderType", "updateCheckDisabledUntilEpochMillis", "cornerStyle", "cornerScale", "cornerAnimThrottle", "hapticsStrength", "buttonShadow", "displayMode")) {
            assertFalse(stored.contains(retired))
        }
        assertEquals("legacy", prefs.toSettings().displaySetting.userNickname)
    }

    @Test
    fun `retired developer mode key is ignored without affecting settings`() {
        val prefs = mutablePreferencesOf(booleanPreferencesKey("developer_mode") to true)

        val settings = prefs.toSettings()
        assertEquals(true, settings.dynamicColor)
        assertEquals(settings, prefs.toSettings())
    }

    @Test
    fun `retired card layout is ignored and dropped without losing other display settings`() {
        for (enabled in listOf(true, false)) {
            val prefs = mutablePreferencesOf(
                SettingsStore.DISPLAY_SETTING to """{"userNickname":"L3","settingsCardLayout":$enabled}"""
            )
            val settings = prefs.toSettings()
            assertEquals("L3", settings.displaySetting.userNickname)
            prefs.putSettings(settings)
            assertFalse(prefs[SettingsStore.DISPLAY_SETTING].orEmpty().contains("settingsCardLayout"))
            assertEquals(settings.displaySetting, prefs.toSettings().displaySetting)
        }
    }

    @Test
    fun `sub-agent models survive a preferences round trip`() {
        val preferences = mutablePreferencesOf(SettingsStore.SUB_AGENT_MODELS to """["${id(1)}","${id(2)}"]""")

        assertEquals(listOf(id(1), id(2)), preferences.toSettings().subAgentModelIds)
    }

    @Test
    fun `missing keys read as first launch values`() {
        val settings = emptyPreferences().toSettings()

        assertEquals(emptyList<Uuid>(), settings.subAgentModelIds)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.chatModelId)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.fastModelId)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.translateModeId)
        assertEquals(DEFAULT_MODE_INJECTIONS, settings.modeInjections)
        assertEquals(DEFAULT_ASSISTANT_ID, settings.assistantId)
        assertEquals(DEFAULT_SYSTEM_TTS_ID, settings.selectedTTSProviderId)
        assertEquals(null, settings.selectedASRProviderId)
        assertEquals(null, settings.memoryModelId)
        assertEquals(true, settings.dynamicColor)
        assertEquals(8080, settings.webServerPort)
        assertEquals(false, settings.sshServerEnabled)
        assertEquals(2222, settings.sshServerPort)
        assertEquals(false, settings.sshServerAllowLan)
        assertEquals(false, settings.enableToolAutoApproval)
    }

    @Test
    fun `unknown reasoning level reads as auto`() {
        val preferences = mutablePreferencesOf(SettingsStore.FAST_MODEL_REASONING_LEVEL to "REMOVED_LEVEL")

        assertEquals(ReasoningLevel.AUTO, preferences.toSettings().fastModelReasoningLevel)
    }

    @Test
    fun `clearing the asr provider removes its key`() {
        val preferences = mutablePreferencesOf().apply { putSettings(SAMPLE) }

        preferences.putSettings(SAMPLE.copy(selectedASRProviderId = null), persisted = SAMPLE)

        assertFalse(SettingsStore.SELECTED_ASR_PROVIDER in preferences)
        assertEquals(null, preferences.toSettings().selectedASRProviderId)
    }

    @Test
    fun `only changed fields are written`() {
        val preferences = mutablePreferencesOf().apply { putSettings(SAMPLE) }
        // 盘上的值故意和已落盘的那份不一致：没变的字段如果也被重写，它就会变回去
        preferences[SettingsStore.TITLE_PROMPT] = "on disk"

        preferences.putSettings(SAMPLE.copy(themeId = "changed"), persisted = SAMPLE)

        assertEquals("changed", preferences[SettingsStore.THEME_ID])
        assertEquals("on disk", preferences[SettingsStore.TITLE_PROMPT])
    }



    @Test
    fun `legacy token and meter switches migrate to three-state display`() {
        val cases = listOf(
            """{"showTokenUsage":true,"contextMeterStyle":"BAR"}""" to TokenStatsDisplay.DETAILED,
            """{"showTokenUsage":true,"contextMeterStyle":"RING"}""" to TokenStatsDisplay.DETAILED,
            """{"showTokenUsage":false,"contextMeterStyle":"BAR"}""" to TokenStatsDisplay.BRIEF,
            """{"showTokenUsage":true,"contextMeterStyle":"OFF"}""" to TokenStatsDisplay.DETAILED,
            """{"showTokenUsage":false,"contextMeterStyle":"OFF"}""" to TokenStatsDisplay.OFF,
        )
        for ((json, expected) in cases) {
            val preferences = mutablePreferencesOf(SettingsStore.DISPLAY_SETTING to json)
            assertEquals(expected, preferences.toSettings().displaySetting.effectiveTokenStatsDisplay)
        }
    }

    @Test
    fun `ring choice survives display detail changes and storage`() {
        val ring = DisplaySetting(contextMeterStyle = ContextMeterStyle.RING)
        for (mode in listOf(TokenStatsDisplay.BRIEF, TokenStatsDisplay.DETAILED)) {
            val display = ring.withTokenStatsDisplay(mode)
            val preferences = mutablePreferencesOf(
                SettingsStore.DISPLAY_SETTING to JsonInstant.encodeToString(display),
            )
            val restored = preferences.toSettings().displaySetting
            assertEquals(mode, restored.effectiveTokenStatsDisplay)
            assertEquals(ContextMeterStyle.RING, restored.contextMeterStyle)
        }
        assertEquals(TokenStatsDisplay.OFF, ring.withTokenStatsDisplay(TokenStatsDisplay.OFF).effectiveTokenStatsDisplay)
    }

    @Test
    fun `choosing a display mode syncs legacy switches and round-trips`() {
        for (mode in TokenStatsDisplay.entries) {
            val display = DisplaySetting().withTokenStatsDisplay(mode)
            assertEquals(mode == TokenStatsDisplay.DETAILED, display.showTokenUsage)
            assertEquals(
                if (mode == TokenStatsDisplay.OFF) ContextMeterStyle.OFF else ContextMeterStyle.BAR,
                display.contextMeterStyle,
            )
            val preferences = mutablePreferencesOf(
                SettingsStore.DISPLAY_SETTING to JsonInstant.encodeToString(display),
            )
            assertEquals(mode, preferences.toSettings().displaySetting.effectiveTokenStatsDisplay)
        }
    }

}

private fun id(n: Int) = Uuid.parse("00000000-0000-0000-0000-%012d".format(n))

// 每个字段都取了和默认值不同的值
private val SAMPLE = Settings(
    dynamicColor = false,
    themeId = "custom",
    customThemes = listOf(CustomTheme(id = "theme", name = "Theme")),
    palette = PaletteSetting(
        presetId = "ocean",
        light = PaletteColors(primary = 0xFF112233, onPrimary = 0xFF445566),
        dark = PaletteColors(primary = 0xFF778899),
    ),
    appLockEnabled = true,
    appLockTimeoutMinutes = 15,
    displaySetting = DisplaySetting(userNickname = "me"),
    networkSetting = NetworkSetting(
        userAgent = "agent",
        retryMaxCount = 5,
        retryIntervalSeconds = 3,
        retryErrorCodes = "429,500",
    ),
    favoriteModels = listOf(id(30)),
    subAgentModelIds = listOf(id(1), id(2)),
    chatModelId = id(1),
    fastModelId = id(2),
    fastModelReasoningLevel = ReasoningLevel.LOW,
    memoryModelId = id(6),
    memoryModelReasoningLevel = ReasoningLevel.HIGH,
    imageGenerationModelId = id(3),
    enableAutoTitle = false,
    enableMessageQueue = false,
    enableToolAutoApproval = true,
    titlePrompt = "title",
    translateModeId = id(4),
    translatePrompt = "translate",
    translateThinkingBudget = 1024,
    translateTargetLanguage = "ja",
    enableSuggestion = false,
    suggestionPrompt = "suggestion",
    ocrModelId = id(5),
    ocrPrompt = "ocr",
    imageSendQuality = 0,
    assistantId = id(20),
    providers = listOf(ProviderSetting.OpenAI(id = id(31), name = "Provider")),
    deletedBuiltInProviderIds = setOf(id(32).toString()),
    providerAvatars = mapOf(id(31).toString() to Avatar.Image("https://example.com/avatar.png")),
    providerGroups = listOf("work"),
    providerGroupAssignments = mapOf(id(31).toString() to "work"),
    providerProxies = mapOf("api.example.com" to "socks5://127.0.0.1:1080"),
    providerProxyUsernames = mapOf("api.example.com" to "user"),
    providerProxyPasswords = mapOf("api.example.com" to "pass"),
    customCaCertificates = listOf("-----BEGIN CERTIFICATE-----"),
    chatGPTRegistrations = listOf(ChatGPTRegistration(clientId = "oaiapp_1", subject = "account")),
    assistants = listOf(Assistant(id = id(20), name = "Assistant")),
    assistantTags = listOf(Tag(id = id(7), name = "tag")),
    searchServices = listOf(
        SearchServiceOptions.BingLocalOptions(id = id(21)),
        SearchServiceOptions.BingLocalOptions(id = id(22)),
    ),
    searchCommonOptions = SearchCommonOptions(resultSize = 3),
    searchServiceSelected = 1,
    enabledSearchServiceIds = setOf(id(21).toString()),
    mcpServers = listOf(McpServerConfig.SseTransportServer(id = id(8), url = "https://example.com/sse")),
    toolOverrides = listOf(
        ToolOverride(
            name = "clipboard_tool",
            description = "overridden description",
            instructions = "overridden instructions",
            parameters = """{"type":"object","properties":{}}""",
        )
    ),
    toolRuntime = mapOf(
        "workspace_read_file" to ToolRuntimeSetting(
            returnDetails = false,
            minRounds = 3,
        )
    ),
    webDavConfig = WebDavConfig(url = "https://dav.example.com"),
    s3Config = S3Config(bucket = "backup"),
    uploadS3Config = S3Config(bucket = "upload"),
    assetStorageType = AssetStorageType.WEBDAV,
    uploadWebDavConfig = WebDavConfig(
        url = "https://dav.example.com",
        username = "user",
        password = "pass",
        path = "media",
    ),
    mediaGenerationProviders = listOf(MediaGenerationProviderSetting.OpenAI(id = id(9))),
    ttsProviders = DEFAULT_TTS_PROVIDERS + TTSProviderSetting.OpenAI(id = id(23), name = "TTS"),
    selectedTTSProviderId = id(10),
    defaultTTSPlaybackSpeed = 1.5f,
    asrProviders = listOf(ASRProviderSetting.OpenAIRealtime(id = id(11))),
    selectedASRProviderId = id(11),
    modeInjections = listOf(PromptInjection.ModeInjection(id = id(14), name = "mode")),
    lorebooks = listOf(Lorebook(id = id(12), name = "lorebook")),
    quickMessages = listOf(QuickMessage(id = id(13), title = "hi")),
    guideMessages = listOf(QuickMessage(id = id(41), title = "guide", content = "keep it")),
    webServerEnabled = true,
    webServerPort = 9090,
    webServerJwtEnabled = true,
    webServerAccessPassword = "secret",
    webServerLocalhostOnly = true,
    sshServerEnabled = true,
    sshServerPort = 2223,
    sshServerAllowLan = true,
    toolMaxParallel = 9,
    backupReminderConfig = BackupReminderConfig(enabled = true),
    backupFormat = "FULL",
    sponsorAlertDismissedAt = 7,
)

private val STORED_KEYS = setOf(
    "dynamic_color",
    "theme_id",
    "custom_themes",
    "palette",
    "display_setting",
    "network_setting",
    "app_lock_enabled",
    "app_lock_timeout_minutes",
    "favorite_models",
    "sub_agent_models",
    "chat_model",
    "fast_model",
    "fast_model_reasoning_level",
    "memory_model",
    "memory_model_reasoning_level",
    "translate_model",
    "enable_suggestion",
    "enable_auto_title",
    "enable_message_queue",
    "enable_tool_auto_approval",
    "image_generation_model",
    "title_prompt",
    "translation_prompt",
    "translate_thinking_budget",
    "translate_target_language",
    "suggestion_prompt",
    "ocr_model",
    "ocr_prompt",
    "image_send_quality",
    "providers",
    "deleted_builtin_providers",
    "provider_avatars",
    "provider_groups",
    "provider_group_assignments",
    "provider_proxies",
    "provider_proxy_usernames",
    "provider_proxy_passwords",
    "custom_ca_certificates",
    "chatgpt_registrations",
    "select_assistant",
    "tool_max_parallel",
    "assistants",
    "assistant_tags",
    "search_services",
    "search_common",
    "search_selected",
    "enabled_search_service_ids",
    "mcp_servers",
    "tool_overrides",
    "tool_runtime",
    "webdav_config",
    "s3_config",
    "upload_s3_config",
    "upload_webdav_config",
    "asset_storage_type",
    "media_generation_providers",
    "tts_providers",
    "selected_tts_provider",
    "default_tts_playback_speed",
    "asr_providers",
    "selected_asr_provider",
    "web_server_enabled",
    "web_server_port",
    "web_server_jwt_enabled",
    "web_server_access_password",
    "web_server_localhost_only",
    "ssh_server_enabled",
    "ssh_server_port",
    "ssh_server_allow_lan",
    "mode_injections",
    "lorebooks",
    "quick_messages",
    "guide_messages",
    "backup_reminder_config",
    "backup_format",
    "sponsor_alert_dismissed_at",
)

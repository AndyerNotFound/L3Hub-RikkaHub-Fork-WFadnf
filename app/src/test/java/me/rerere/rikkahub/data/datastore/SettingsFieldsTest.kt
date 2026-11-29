package me.rerere.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlin.uuid.Uuid
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ProviderSetting
import me.rerere.asr.ASRProviderSetting
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.datastore.migration.RetiredAppearanceCleanup
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.ExecutionPermission
import me.rerere.rikkahub.data.model.ImageCrop
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.model.ToolOverride
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.ui.theme.CustomTheme
import me.rerere.rikkahub.ui.theme.PaletteColors
import me.rerere.rikkahub.ui.theme.PaletteSetting
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsFieldsTest {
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
        assertEquals(true, stored["dynamic_color"])
        assertEquals(9090, stored["web_server_port"])
        assertEquals(1.5f, stored["default_tts_playback_speed"])
        assertEquals("title", stored["title_prompt"])
        assertEquals("00000000-0000-0000-0000-000000000001", stored["chat_model"])
        assertEquals(id(32).toString(), stored["model_fingerprint_model"])
        assertEquals(false, stored["model_fingerprint_strict_mode"])
        assertEquals("LOW", stored["fast_model_reasoning_level"])
        assertEquals("""[{"id":"00000000-0000-0000-0000-000000000007","name":"tag"}]""", stored["assistant_tags"])
        assertEquals("""{"resultSize":3}""", stored["search_common"])
        assertEquals(
            """[{"name":"clipboard_tool","description":"overridden description","instructions":"overridden instructions","parameters":"{\"type\":\"object\",\"properties\":{}}"}]""",
            stored["tool_overrides"],
        )
    }

    // 高级外观下线后：盘上没有那份 JSON，显示设置里也不再写出那批退役键
    @Test
    fun `retired appearance fields are neither stored nor serialized`() {
        val stored = mutablePreferencesOf().apply { putSettings(SAMPLE) }.asMap().mapKeys { it.key.name }

        assertFalse("advanced_appearance_setting" in stored)

        val display = JsonInstant
            .parseToJsonElement(JsonInstant.encodeToString(DisplaySetting.serializer(), SAMPLE.displaySetting))
            .jsonObject
        RetiredAppearanceCleanup.retiredDisplayKeys().forEach { key ->
            assertFalse("显示设置里不该再有退役键 $key", key in display)
        }
        // 还在用的显示项照旧落盘：顶栏背景、动态模糊、普通消息样式
        assertTrue("showTopBarBackground" in display)
        assertTrue("motionBlur" in display)
        assertTrue("chatMessageBackgroundStyle" in display)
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
    fun `missing keys read as first launch values`() {
        val settings = emptyPreferences().toSettings()

        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.chatModelId)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.fastModelId)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.translateModeId)
        assertEquals(DEFAULT_MODE_INJECTIONS, settings.modeInjections)
        assertEquals(DEFAULT_ASSISTANT_ID, settings.assistantId)
        assertEquals(DEFAULT_SYSTEM_TTS_ID, settings.selectedTTSProviderId)
        assertEquals(null, settings.selectedASRProviderId)
        assertEquals(null, settings.memoryModelId)
        assertEquals(null, settings.modelFingerprintModelId)
        assertTrue(settings.modelFingerprintStrictMode)
        // 朴素外观：新装不跟壁纸取色
        assertEquals(false, settings.dynamicColor)
        // 顶栏背景是普通显示项，跟高级外观无关，仍然默认关
        assertEquals(false, settings.displaySetting.showTopBarBackground)
        assertEquals(8080, settings.webServerPort)
        assertEquals(false, settings.sshServerEnabled)
        assertEquals(2222, settings.sshServerPort)
        assertEquals(false, settings.sshServerAllowLan)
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
    fun `display field edit keeps unrelated latest settings`() {
        // Create the page callback before another page changes the shared display settings.
        val pauseUpdates: DisplaySetting.() -> DisplaySetting = {
            copy(updateCheckDisabledUntilEpochMillis = 123_456L)
        }
        val latest = Settings(
            displaySetting = DisplaySetting(
                showTopBarBackground = true,
                motionBlur = MotionBlurSetting(radius = 9),
                assistantChatBubbleStyleOverrides = ChatBubbleStyleOverrides(cornerRadius = 20f),
                userChatBubbleStyleOverrides = ChatBubbleStyleOverrides(borderWidth = 2f),
                thinkingToolCardStyleOverrides = ChatBubbleStyleOverrides(blurSigma = 10f),
            ),
        )

        val updated = latest.applyDisplaySettingEdit(pauseUpdates)

        assertEquals(
            latest.copy(displaySetting = latest.displaySetting.copy(updateCheckDisabledUntilEpochMillis = 123_456L)),
            updated,
        )
        val resumed = updated.applyDisplaySettingEdit { copy(updateCheckDisabledUntilEpochMillis = 0L) }
        assertEquals(latest, resumed)
    }

    @Test
    fun `display edits preserve nested fields but replace an avatar as a unit`() {
        val latest = Settings(
            displaySetting = DisplaySetting(
                motionBlur = MotionBlurSetting(radius = 7, durationMillis = 520),
                userAvatar = Avatar.Image(
                    url = "old.gif",
                    crop = ImageCrop(0f, 0f, .5f, .5f),
                ),
            ),
        )

        val updated = latest
            .applyDisplaySettingEdit { copy(motionBlur = motionBlur.copy(radius = 12)) }
            .applyDisplaySettingEdit { copy(userAvatar = Avatar.Image("new.gif")) }

        assertEquals(12, updated.displaySetting.motionBlur.radius)
        assertEquals(520, updated.displaySetting.motionBlur.durationMillis)
        assertEquals(Avatar.Image("new.gif"), updated.displaySetting.userAvatar)
    }


}

private fun id(n: Int) = Uuid.parse("00000000-0000-0000-0000-%012d".format(n))

// 每个字段都取了和默认值不同的值
private val SAMPLE = Settings(
    dynamicColor = true,
    themeId = "custom",
    customThemes = listOf(CustomTheme(id = "theme", name = "Theme")),
    palette = PaletteSetting(
        presetId = "ocean",
        light = PaletteColors(primary = 0xFF112233, onPrimary = 0xFF445566),
        dark = PaletteColors(primary = 0xFF778899),
    ),
    developerMode = true,
    appLockEnabled = true,
    appLockTimeoutMinutes = 15,
    displaySetting = DisplaySetting(
        userNickname = "me",
        displayMode = DisplayMode.LANDSCAPE,
        // 输入框样式也走一遍读写：默认是 AGENT，样本取另一档才测得出
        inputStyle = InputStyle.CLASSIC,
    ),
    networkSetting = NetworkSetting(
        userAgent = "agent",
        retryMaxCount = 5,
        retryIntervalSeconds = 3,
        retryErrorCodes = "429,500",
    ),
    favoriteModels = listOf(id(30)),
    chatModelId = id(1),
    fastModelId = id(2),
    fastModelReasoningLevel = ReasoningLevel.LOW,
    memoryModelId = id(6),
    memoryModelReasoningLevel = ReasoningLevel.HIGH,
    imageGenerationModelId = id(3),
    modelFingerprintModelId = id(32),
    modelFingerprintStrictMode = false,
    enableAutoTitle = false,
    enableMessageQueue = false,
    titlePrompt = "title",
    translateModeId = id(4),
    translatePrompt = "translate",
    translateThinkingBudget = 1024,
    translateTargetLanguage = "ja",
    enableSuggestion = false,
    suggestionPrompt = "suggestion",
    ocrModelId = id(5),
    ocrPrompt = "ocr",
    assistantId = id(20),
    providers = listOf(ProviderSetting.OpenAI(id = id(31), name = "Provider")),
    deletedBuiltInProviderIds = setOf(id(32).toString()),
    providerGroups = listOf("work"),
    providerGroupAssignments = mapOf(id(31).toString() to "work"),
    providerProxies = mapOf("api.example.com" to "socks5://127.0.0.1:1080"),
    providerProxyUsernames = mapOf("api.example.com" to "user"),
    providerProxyPasswords = mapOf("api.example.com" to "pass"),
    customCaCertificates = listOf("-----BEGIN CERTIFICATE-----"),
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
    ttsProviders = DEFAULT_TTS_PROVIDERS.take(1),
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
    subAgentMaxParallel = 5,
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
    "developer_mode",
    "app_lock_enabled",
    "app_lock_timeout_minutes",
    "favorite_models",
    "chat_model",
    "fast_model",
    "fast_model_reasoning_level",
    "memory_model",
    "memory_model_reasoning_level",
    "translate_model",
    "enable_suggestion",
    "enable_auto_title",
    "enable_message_queue",
    "image_generation_model",
    "model_fingerprint_model",
    "model_fingerprint_strict_mode",
    "title_prompt",
    "translation_prompt",
    "translate_thinking_budget",
    "translate_target_language",
    "suggestion_prompt",
    "ocr_model",
    "ocr_prompt",
    "providers",
    "deleted_builtin_providers",
    "provider_groups",
    "provider_group_assignments",
    "provider_proxies",
    "provider_proxy_usernames",
    "provider_proxy_passwords",
    "custom_ca_certificates",
    "select_assistant",
    "sub_agent_max_parallel",
    "assistants",
    "assistant_tags",
    "search_services",
    "search_common",
    "search_selected",
    "enabled_search_service_ids",
    "mcp_servers",
    "tool_overrides",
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

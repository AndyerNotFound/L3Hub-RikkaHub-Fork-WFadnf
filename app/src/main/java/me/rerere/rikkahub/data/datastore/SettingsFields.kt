package me.rerere.rikkahub.data.datastore

import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import me.rerere.ai.core.ReasoningLevel
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.decodeToolRuntimeSettings
import me.rerere.rikkahub.data.model.encodeToolRuntimeSettings
import kotlin.reflect.KProperty1
import kotlin.uuid.Uuid

/**
 * [Settings] 的一个字段和它在 DataStore 里的 key 的对应关系。
 *
 * 读、写、判断有没有变化都从这里走，新增字段只要在 [SETTINGS_FIELDS] 里加一行。
 */
internal class SettingsField<T, P : Any>(
    val key: Preferences.Key<P>,
    val property: KProperty1<Settings, T>,
    private val set: Settings.(T) -> Settings,
    private val encode: (T) -> P?,
    private val decode: (P) -> T,
) {
    fun changed(old: Settings, new: Settings): Boolean = property.get(old) != property.get(new)

    /** key 不存在时保留 [settings] 里原有的值。 */
    fun read(preferences: Preferences, settings: Settings): Settings {
        val stored = preferences[key] ?: return settings
        return settings.set(decode(stored))
    }

    /** 把这个字段恢复成 key 不存在时的取值。 */
    fun reset(settings: Settings): Settings = settings.set(property.get(MISSING_KEY_DEFAULTS))

    /** 编码结果为 null 时删除 key。 */
    fun write(preferences: MutablePreferences, settings: Settings) {
        val encoded = encode(property.get(settings))
        if (encoded != null) preferences[key] = encoded else preferences.remove(key)
    }
}

/** 原样存取的基本类型。 */
private fun <T : Any> plain(
    key: Preferences.Key<T>,
    property: KProperty1<Settings, T>,
    set: Settings.(T) -> Settings,
) = SettingsField(key, property, set, encode = { it }, decode = { it })

/** 存成 JSON 字符串。 */
private inline fun <reified T> json(
    key: Preferences.Key<String>,
    property: KProperty1<Settings, T>,
    noinline set: Settings.(T) -> Settings,
) = SettingsField(
    key,
    property,
    set,
    encode = { JsonInstant.encodeToString(it) },
    decode = { JsonInstant.decodeFromString<T>(it) },
)

internal const val SETTINGS_FIELDS_TAG = "SettingsFields"

/** 设置解码里的日志：单测里 android.util.Log 是空实现，会抛，不能让日志把解码带崩。 */
internal fun logSettingsWarning(message: String, error: Throwable? = null) {
    runCatching { Log.w(SETTINGS_FIELDS_TAG, message, error) }
}

internal fun logSettingsError(message: String, error: Throwable? = null) {
    runCatching { Log.e(SETTINGS_FIELDS_TAG, message, error) }
}

/**
 * 多态列表的宽松解码。
 *
 * 提供商、媒体生成、TTS、ASR 都是 sealed 的多态列表：只要有一条子类型不认识
 * （比如其他版本新增的提供商类型），整个字段就会抛 JsonDecodingException，
 * 而设置读不出来会让应用直接起不来。这里改成逐条解码，认不出的只丢那一条。
 */
internal inline fun <reified T : Any> decodeListLenient(raw: String): List<T> {
    return try {
        JsonInstant.decodeFromString<List<T>>(raw)
    } catch (e: SerializationException) {
        val elements = runCatching { JsonInstant.parseToJsonElement(raw).jsonArray }.getOrNull()
        if (elements == null) {
            logSettingsError("设置里的列表整段读不出来，已丢弃", e)
            return emptyList()
        }
        logSettingsWarning("设置有 ${elements.size} 条，其中有不认识的类型，改为逐条读", e)
        elements.mapNotNull { element ->
            runCatching { JsonInstant.decodeFromString<T>(element.toString()) }
                .onFailure {
                    logSettingsWarning("跳过一条读不出来的设置：${element.toString().take(120)}", it)
                }
                .getOrNull()
        }
    }
}

/** 多态列表用：单条读不出来不牵连整份设置（见 [decodeListLenient]）。 */
private inline fun <reified T : Any> jsonListLenient(
    key: Preferences.Key<String>,
    property: KProperty1<Settings, List<T>>,
    noinline set: Settings.(List<T>) -> Settings,
) = SettingsField(
    key,
    property,
    set,
    encode = { JsonInstant.encodeToString(it) },
    decode = { decodeListLenient<T>(it) },
)

private fun uuid(
    key: Preferences.Key<String>,
    property: KProperty1<Settings, Uuid>,
    set: Settings.(Uuid) -> Settings,
) = SettingsField(key, property, set, encode = { it.toString() }, decode = { Uuid.parse(it) })

/** 存枚举名，认不出的值按 AUTO 处理。 */
private fun reasoningLevel(
    key: Preferences.Key<String>,
    property: KProperty1<Settings, ReasoningLevel>,
    set: Settings.(ReasoningLevel) -> Settings,
) = SettingsField(
    key,
    property,
    set,
    encode = { it.name },
    decode = { name -> ReasoningLevel.entries.find { it.name == name } ?: ReasoningLevel.AUTO },
)

private val advancedAppearanceJson by lazy { Json(JsonInstant) { coerceInputValues = true } }

internal val SETTINGS_FIELDS: List<SettingsField<*, *>> = with(SettingsStore) {
    listOf(
        // UI设置
        plain(DYNAMIC_COLOR, Settings::dynamicColor) { copy(dynamicColor = it) },
        plain(THEME_ID, Settings::themeId) { copy(themeId = it) },
        json(CUSTOM_THEMES, Settings::customThemes) { copy(customThemes = it) },
        json(PALETTE, Settings::palette) { copy(palette = it) },
        json(DISPLAY_SETTING, Settings::displaySetting) { copy(displaySetting = it) },
        SettingsField(
            ADVANCED_APPEARANCE_SETTING,
            Settings::advancedAppearanceSetting,
            { copy(advancedAppearanceSetting = it) },
            encode = { JsonInstant.encodeToString(it) },
            decode = { raw ->
                // An unknown appearance enum uses its default; malformed JSON must not reset other settings.
                try {
                    advancedAppearanceJson.decodeFromString<AdvancedAppearanceSetting>(raw)
                } catch (_: SerializationException) {
                    logSettingsWarning("Unable to read advanced appearance settings; using appearance defaults")
                    AdvancedAppearanceSetting()
                }
            },
        ),
        json(NETWORK_SETTING, Settings::networkSetting) { copy(networkSetting = it) },
        plain(DEVELOPER_MODE, Settings::developerMode) { copy(developerMode = it) },

        // 应用锁
        plain(APP_LOCK_ENABLED, Settings::appLockEnabled) { copy(appLockEnabled = it) },
        plain(APP_LOCK_TIMEOUT, Settings::appLockTimeoutMinutes) { copy(appLockTimeoutMinutes = it) },

        // 模型选择
        json(FAVORITE_MODELS, Settings::favoriteModels) { copy(favoriteModels = it) },
        uuid(SELECT_MODEL, Settings::chatModelId) { copy(chatModelId = it) },
        uuid(FAST_MODEL, Settings::fastModelId) { copy(fastModelId = it) },
        reasoningLevel(FAST_MODEL_REASONING_LEVEL, Settings::fastModelReasoningLevel) {
            copy(fastModelReasoningLevel = it)
        },
        SettingsField(
            MEMORY_MODEL,
            Settings::memoryModelId,
            { copy(memoryModelId = it) },
            // 没设置时不存这个 key
            encode = { it?.toString() },
            decode = { Uuid.parse(it) },
        ),
        reasoningLevel(MEMORY_MODEL_REASONING_LEVEL, Settings::memoryModelReasoningLevel) {
            copy(memoryModelReasoningLevel = it)
        },
        uuid(TRANSLATE_MODEL, Settings::translateModeId) { copy(translateModeId = it) },
        plain(ENABLE_SUGGESTION, Settings::enableSuggestion) { copy(enableSuggestion = it) },
        uuid(IMAGE_GENERATION_MODEL, Settings::imageGenerationModelId) { copy(imageGenerationModelId = it) },
        plain(ENABLE_AUTO_TITLE, Settings::enableAutoTitle) { copy(enableAutoTitle = it) },
        plain(ENABLE_MESSAGE_QUEUE, Settings::enableMessageQueue) { copy(enableMessageQueue = it) },
        plain(TITLE_PROMPT, Settings::titlePrompt) { copy(titlePrompt = it) },
        plain(TRANSLATION_PROMPT, Settings::translatePrompt) { copy(translatePrompt = it) },
        plain(TRANSLATE_THINKING_BUDGET, Settings::translateThinkingBudget) { copy(translateThinkingBudget = it) },
        plain(TRANSLATE_TARGET_LANGUAGE, Settings::translateTargetLanguage) { copy(translateTargetLanguage = it) },
        plain(SUGGESTION_PROMPT, Settings::suggestionPrompt) { copy(suggestionPrompt = it) },
        uuid(OCR_MODEL, Settings::ocrModelId) { copy(ocrModelId = it) },
        plain(OCR_PROMPT, Settings::ocrPrompt) { copy(ocrPrompt = it) },

        // 提供商
        jsonListLenient(PROVIDERS, Settings::providers) { copy(providers = it) },
        json(PROVIDER_GROUPS, Settings::providerGroups) { copy(providerGroups = it) },
        json(PROVIDER_GROUP_ASSIGNMENTS, Settings::providerGroupAssignments) {
            copy(providerGroupAssignments = it)
        },
        json(DELETED_BUILT_IN_PROVIDERS, Settings::deletedBuiltInProviderIds) {
            copy(deletedBuiltInProviderIds = it)
        },
        json(PROVIDER_PROXIES, Settings::providerProxies) { copy(providerProxies = it) },
        json(PROVIDER_PROXY_USERNAMES, Settings::providerProxyUsernames) { copy(providerProxyUsernames = it) },
        json(PROVIDER_PROXY_PASSWORDS, Settings::providerProxyPasswords) { copy(providerProxyPasswords = it) },
        json(CUSTOM_CA_CERTIFICATES, Settings::customCaCertificates) { copy(customCaCertificates = it) },

        // 助手
        uuid(SELECT_ASSISTANT, Settings::assistantId) { copy(assistantId = it) },
        plain(SUB_AGENT_MAX_PARALLEL, Settings::subAgentMaxParallel) { copy(subAgentMaxParallel = it) },
        plain(TOOL_MAX_PARALLEL, Settings::toolMaxParallel) { copy(toolMaxParallel = it) },
        plain(SUB_AGENT_MAX_DEPTH, Settings::subAgentMaxDepth) { copy(subAgentMaxDepth = it) },
        json(ASSISTANTS, Settings::assistants) { copy(assistants = it) },
        json(ASSISTANT_TAGS, Settings::assistantTags) { copy(assistantTags = it) },

        // 搜索
        json(SEARCH_SERVICES, Settings::searchServices) { copy(searchServices = it) },
        json(ENABLED_SEARCH_SERVICE_IDS, Settings::enabledSearchServiceIds) {
            copy(enabledSearchServiceIds = it)
        },
        json(SEARCH_COMMON, Settings::searchCommonOptions) { copy(searchCommonOptions = it) },
        plain(SEARCH_SELECTED, Settings::searchServiceSelected) { copy(searchServiceSelected = it) },

        // MCP
        json(MCP_SERVERS, Settings::mcpServers) { copy(mcpServers = it) },

        // 工具覆写
        json(TOOL_OVERRIDES, Settings::toolOverrides) { copy(toolOverrides = it) },

        // 工具运行期设置
        SettingsField(
            TOOL_RUNTIME,
            Settings::toolRuntime,
            { copy(toolRuntime = it) },
            encode = { encodeToolRuntimeSettings(it) },
            decode = { decodeToolRuntimeSettings(it) },
        ),

        // WebDAV
        json(WEBDAV_CONFIG, Settings::webDavConfig) { copy(webDavConfig = it) },

        // S3
        json(S3_CONFIG, Settings::s3Config) { copy(s3Config = it) },
        json(UPLOAD_S3_CONFIG, Settings::uploadS3Config) { copy(uploadS3Config = it) },
        json(UPLOAD_WEBDAV_CONFIG, Settings::uploadWebDavConfig) { copy(uploadWebDavConfig = it) },
        json(ASSET_STORAGE_TYPE, Settings::assetStorageType) { copy(assetStorageType = it) },

        // 媒体生成
        jsonListLenient(MEDIA_GENERATION_PROVIDERS, Settings::mediaGenerationProviders) {
            copy(mediaGenerationProviders = it)
        },

        // TTS
        jsonListLenient(TTS_PROVIDERS, Settings::ttsProviders) { copy(ttsProviders = it) },
        uuid(SELECTED_TTS_PROVIDER, Settings::selectedTTSProviderId) { copy(selectedTTSProviderId = it) },
        plain(DEFAULT_TTS_PLAYBACK_SPEED, Settings::defaultTTSPlaybackSpeed) { copy(defaultTTSPlaybackSpeed = it) },

        // ASR
        jsonListLenient(ASR_PROVIDERS, Settings::asrProviders) { copy(asrProviders = it) },
        SettingsField(
            SELECTED_ASR_PROVIDER,
            Settings::selectedASRProviderId,
            { copy(selectedASRProviderId = it) },
            // 没选时不存这个 key
            encode = { it?.toString() },
            decode = { Uuid.parse(it) },
        ),

        // Web Server
        plain(WEB_SERVER_ENABLED, Settings::webServerEnabled) { copy(webServerEnabled = it) },
        plain(WEB_SERVER_PORT, Settings::webServerPort) { copy(webServerPort = it) },
        plain(WEB_SERVER_JWT_ENABLED, Settings::webServerJwtEnabled) { copy(webServerJwtEnabled = it) },
        plain(WEB_SERVER_ACCESS_PASSWORD, Settings::webServerAccessPassword) { copy(webServerAccessPassword = it) },
        plain(WEB_SERVER_LOCALHOST_ONLY, Settings::webServerLocalhostOnly) { copy(webServerLocalhostOnly = it) },

        // SSH Server
        plain(SSH_SERVER_ENABLED, Settings::sshServerEnabled) { copy(sshServerEnabled = it) },
        plain(SSH_SERVER_PORT, Settings::sshServerPort) { copy(sshServerPort = it) },
        plain(SSH_SERVER_ALLOW_LAN, Settings::sshServerAllowLan) { copy(sshServerAllowLan = it) },

        // 提示词注入
        json(MODE_INJECTIONS, Settings::modeInjections) { copy(modeInjections = it) },
        json(LOREBOOKS, Settings::lorebooks) { copy(lorebooks = it) },
        json(QUICK_MESSAGES, Settings::quickMessages) { copy(quickMessages = it) },
        json(GUIDE_MESSAGES, Settings::guideMessages) { copy(guideMessages = it) },

        // 备份提醒
        json(BACKUP_REMINDER_CONFIG, Settings::backupReminderConfig) { copy(backupReminderConfig = it) },
        plain(BACKUP_FORMAT, Settings::backupFormat) { copy(backupFormat = it) },

        // 赞助提醒
        plain(SPONSOR_ALERT_DISMISSED_AT, Settings::sponsorAlertDismissedAt) { copy(sponsorAlertDismissedAt = it) },
    )
}

/**
 * key 不存在时各字段的取值。
 *
 * 和 [Settings] 构造函数的默认值只有一处不同，沿用的是一直以来的读取行为：没选过的模型指向内置的自动模型。
 */
private val MISSING_KEY_DEFAULTS = Settings(
    chatModelId = DEFAULT_AUTO_MODEL_ID,
    fastModelId = DEFAULT_AUTO_MODEL_ID,
    translateModeId = DEFAULT_AUTO_MODEL_ID,
)

/** 解码出的是盘上的原始值，还没有经过 [normalized]。 */
internal fun Preferences.toSettings(): Settings =
    SETTINGS_FIELDS.fold(MISSING_KEY_DEFAULTS) { settings, field -> field.read(this, settings) }

/**
 * 把 [settings] 写进 Preferences。
 *
 * 给了 [persisted]（盘上现有的那一份）时只写和它不同的字段：整份设置的 JSON 编码很重，没变的字段不用重新编码。
 */
internal fun MutablePreferences.putSettings(settings: Settings, persisted: Settings? = null) {
    SETTINGS_FIELDS.forEach { field ->
        if (persisted == null || field.changed(persisted, settings)) {
            field.write(this, settings)
        }
    }
}

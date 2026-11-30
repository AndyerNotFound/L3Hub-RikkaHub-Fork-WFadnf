package me.rerere.rikkahub.data.datastore.migration

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.data.datastore.DEFAULT_AUTO_MODEL_ID
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.utils.JsonInstant

/** 在多态设置解码前应用与备份、增量同步相同的退役提供商清理规则。 */
class PreferenceStoreV8Migration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        (currentData[SettingsStore.VERSION] ?: 0) < VERSION || containsRetiredProvider(currentData)

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        if (containsRetiredProvider(currentData)) {
            val providers = currentData.legacyProviders() ?: JsonArray(emptyList())
            val original = mutableMapOf<String, JsonElement>("providers" to providers)
            for ((key, field) in JSON_FIELDS) {
                if (key == SettingsStore.PROVIDERS) continue
                val raw = currentData[key] ?: continue
                // 读不出来的字段原样留在盘上，不因为别处要迁移就把它丢掉。
                original[field] = parseStoredJson(raw) ?: continue
            }
            for ((key, field) in MODEL_SELECTIONS) {
                currentData[key]?.let { original[field] = JsonPrimitive(it) }
            }

            val migrated = original.toMutableMap()
            RetiredLocalProviderCleanup.pruneSettings(migrated, DEFAULT_AUTO_MODEL_ID.toString())
            for ((key, field) in JSON_FIELDS) {
                val updated = migrated[field]
                if (updated != null && updated != original[field]) {
                    prefs[key] = JsonInstant.encodeToString(updated)
                }
            }
            for ((key, field) in MODEL_SELECTIONS) {
                if (migrated[field] == original[field]) continue
                val updated = (migrated[field] as? JsonPrimitive)?.content
                if (updated == null) prefs.remove(key) else prefs[key] = updated
            }
        }
        // 降级装过旧包可能重新写入旧类型。重新清理时保留更高的数据版本号。
        prefs[SettingsStore.VERSION] = maxOf(currentData[SettingsStore.VERSION] ?: 0, VERSION)
        return prefs.toPreferences()
    }

    override suspend fun cleanUp() {}

    private fun containsRetiredProvider(preferences: Preferences): Boolean {
        val raw = preferences[SettingsStore.PROVIDERS] ?: return false
        // 每次启动都会问一遍：先按关键字跳过解析，别为了没过期的版本把整份提供商 JSON 读一次。
        if (!RetiredLocalProviderCleanup.mightContainRetiredType(raw)) return false
        return (parseStoredJson(raw) as? JsonArray)
            ?.let(RetiredLocalProviderCleanup::containsRetiredProvider) == true
    }

    private fun Preferences.legacyProviders(): JsonArray? =
        parseStoredJson(this[SettingsStore.PROVIDERS]) as? JsonArray

    private companion object {
        const val VERSION = 8
    }
}

private val JSON_FIELDS = mapOf(
    SettingsStore.PROVIDERS to "providers",
    SettingsStore.PROVIDER_GROUP_ASSIGNMENTS to "providerGroupAssignments",
    SettingsStore.FAVORITE_MODELS to "favoriteModels",
    SettingsStore.ASSISTANTS to "assistants",
)

private val MODEL_SELECTIONS = mapOf(
    SettingsStore.SELECT_MODEL to "chatModelId",
    SettingsStore.FAST_MODEL to "fastModelId",
    SettingsStore.TRANSLATE_MODEL to "translateModeId",
    SettingsStore.MEMORY_MODEL to "memoryModelId",
    SettingsStore.MODEL_FINGERPRINT_MODEL to "modelFingerprintModelId",
    SettingsStore.IMAGE_GENERATION_MODEL to "imageGenerationModelId",
    SettingsStore.OCR_MODEL to "ocrModelId",
)

private fun parseStoredJson(raw: String?): JsonElement? {
    return raw?.let { runCatching { JsonInstant.parseToJsonElement(it) }.getOrNull() }
}

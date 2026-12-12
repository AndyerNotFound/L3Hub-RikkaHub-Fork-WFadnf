package me.rerere.rikkahub.data.datastore.migration

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.utils.JsonInstant

/** Remove retired settings on disk, before their now-unsupported provider types are decoded. */
class PreferenceStoreV6Migration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        (currentData[SettingsStore.VERSION] ?: 0) < 6 || currentData[LEGACY_APPEARANCE] != null

    override suspend fun migrate(currentData: Preferences): Preferences {
        val preferences = currentData.toMutablePreferences()
        val fields = mutableMapOf<String, JsonElement>()
        JSON_FIELDS.forEach { (name, key) ->
            preferences[key]?.let { raw ->
                // An unreadable unrelated field must never be replaced with empty/default data.
                runCatching { JsonInstant.parseToJsonElement(raw) }.getOrNull()?.let { fields[name] = it }
            }
        }
        MODEL_FIELDS.forEach { (name, key) ->
            preferences[key]?.let { fields[name] = JsonPrimitive(it) }
        }
        preferences[LEGACY_APPEARANCE]?.let { raw ->
            runCatching { JsonInstant.parseToJsonElement(raw) }.getOrNull()?.let {
                fields["advancedAppearanceSetting"] = it
            }
        }
        preferences[CLEANUP]?.let { raw ->
            runCatching { JsonInstant.parseToJsonElement(raw) }.getOrNull()?.let {
                fields[RetiredFeatureSettings.CLEANUP_KEY] = it
            }
        }
        val result = RetiredFeatureSettings.clean(JsonObject(fields))
        JSON_FIELDS.forEach { (name, key) ->
            result.settings[name]?.let { preferences[key] = JsonInstant.encodeToString(it) }
        }
        MODEL_FIELDS.forEach { (name, key) ->
            val value = result.settings[name] as? JsonPrimitive
            if (value != null && value != kotlinx.serialization.json.JsonNull) {
                preferences[key] = value.content
            } else if (name in result.settings) {
                preferences.remove(key)
            }
        }
        preferences.remove(LEGACY_APPEARANCE)
        if (!result.cleanup.isEmpty) preferences[CLEANUP] = JsonInstant.encodeToString(result.cleanup.toJson())
        preferences[SettingsStore.VERSION] = maxOf(currentData[SettingsStore.VERSION] ?: 0, 6)
        return preferences.toPreferences()
    }

    override suspend fun cleanUp() {}

    internal companion object {
        val LEGACY_APPEARANCE = stringPreferencesKey("advanced_appearance_setting")
        val CLEANUP = stringPreferencesKey("retired_feature_cleanup")
        private val JSON_FIELDS = mapOf(
            "displaySetting" to SettingsStore.DISPLAY_SETTING,
            "providers" to SettingsStore.PROVIDERS,
            "providerGroupAssignments" to SettingsStore.PROVIDER_GROUP_ASSIGNMENTS,
            "deletedBuiltInProviderIds" to SettingsStore.DELETED_BUILT_IN_PROVIDERS,
            "favoriteModels" to SettingsStore.FAVORITE_MODELS,
            "assistants" to SettingsStore.ASSISTANTS,
        )
        private val MODEL_FIELDS = mapOf(
            "chatModelId" to SettingsStore.SELECT_MODEL,
            "fastModelId" to SettingsStore.FAST_MODEL,
            "memoryModelId" to SettingsStore.MEMORY_MODEL,
            "translateModeId" to SettingsStore.TRANSLATE_MODEL,
            "imageGenerationModelId" to SettingsStore.IMAGE_GENERATION_MODEL,
            "ocrModelId" to SettingsStore.OCR_MODEL,
        )
    }
}

package me.rerere.rikkahub.data.datastore

import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.datastore.migration.PreferenceStoreV8Migration
import me.rerere.rikkahub.data.datastore.migration.SettingsJsonMigrator
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class PreferenceStoreV8MigrationTest {
    private val migration = PreferenceStoreV8Migration()
    private val liteRtModel = "10000000-0000-4000-8000-000000000001"
    private val ggufModel = "10000000-0000-4000-8000-000000000002"
    private val onnxModel = "10000000-0000-4000-8000-000000000003"
    private val onlineModel = "20000000-0000-4000-8000-000000000001"
    private val liteRtProvider = "30000000-0000-4000-8000-000000000001"
    private val onlineProvider = "30000000-0000-4000-8000-000000000002"

    private val providers = """
        [
          {"type":"litert","id":"$liteRtProvider","models":[{"id":"$liteRtModel"}],"modelPath":"/old/weights"},
          {"type":"gguf","models":[{"id":"$ggufModel"}],"modelPath":"/external/model.gguf"},
          {"type":"onnx","models":[{"id":"$onnxModel"}]},
          {"type":"openai","id":"$onlineProvider","name":"GGUF gateway","baseUrl":"http://127.0.0.1:8000/v1",
           "models":[{"id":"$onlineModel","modelId":"kept","ocrModelId":"$onnxModel",
                      "providerOverwrite":{"type":"litert","modelPath":"/old/other"}}]}
        ]
    """.trimIndent()
    private val assistants = """
        [{"name":"助手","chatModelId":"$liteRtModel","dreamingModelId":"$ggufModel",
          "heartbeat":{"enabled":true,"modelId":"$onnxModel"}},
         {"name":"保留配置","chatModelId":"$onlineModel","dreamingModelId":"$onlineModel",
          "heartbeat":{"modelId":"$onlineModel"}}]
    """.trimIndent()
    private val groups = """{"$liteRtProvider":"模型","$onlineProvider":"模型"}"""
    private val favorites = """["$liteRtModel","$ggufModel","$onlineModel"]"""

    @Test
    fun upgradeDropsRetiredSettingsBeforeDecoding() = runTest {
        val before = mutablePreferencesOf(
            SettingsStore.VERSION to 7,
            SettingsStore.PROVIDERS to providers,
            SettingsStore.ASSISTANTS to assistants,
            SettingsStore.PROVIDER_GROUP_ASSIGNMENTS to groups,
            SettingsStore.FAVORITE_MODELS to favorites,
            SettingsStore.SELECT_MODEL to liteRtModel,
            SettingsStore.FAST_MODEL to ggufModel,
            SettingsStore.TRANSLATE_MODEL to onnxModel,
            SettingsStore.MEMORY_MODEL to onnxModel,
            SettingsStore.IMAGE_GENERATION_MODEL to ggufModel,
            SettingsStore.MODEL_FINGERPRINT_MODEL to onlineModel,
            SettingsStore.OCR_MODEL to liteRtModel,
            SettingsStore.THEME_ID to "custom-theme",
        ).toPreferences()

        assertTrue(migration.shouldMigrate(before))
        val after = migration.migrate(before)

        assertEquals(8, after[SettingsStore.VERSION])
        assertFalse(migration.shouldMigrate(after))
        assertNull(after[SettingsStore.MEMORY_MODEL])
        assertNull(after[SettingsStore.IMAGE_GENERATION_MODEL])
        assertNull(after[SettingsStore.OCR_MODEL])
        assertEquals(onlineModel, after[SettingsStore.MODEL_FINGERPRINT_MODEL])
        assertEquals("custom-theme", after[SettingsStore.THEME_ID])
        assertMigratedSettings(after.toSettings())
    }

    @Test
    fun anOldBackupDecodesWithItsOtherSettingsIntact() {
        val before = """
            {"providers":$providers,"assistants":$assistants,"providerGroupAssignments":$groups,
             "favoriteModels":$favorites,"providerGroups":["模型"],
             "chatModelId":"$liteRtModel","fastModelId":"$ggufModel","translateModeId":"$onnxModel",
             "memoryModelId":"$onnxModel","imageGenerationModelId":"$ggufModel","ocrModelId":"$liteRtModel",
             "modelFingerprintModelId":"$onlineModel","launchCount":21,"appLanguageTag":"zh-CN"}
        """.trimIndent()

        val migrated = SettingsJsonMigrator.migrate(before)
        assertEquals(migrated, SettingsJsonMigrator.migrate(migrated))
        val root = JsonInstant.parseToJsonElement(migrated).jsonObject
        assertEquals("21", root["launchCount"].toString())
        assertEquals("\"zh-CN\"", root["appLanguageTag"].toString())
        assertFalse("imageGenerationModelId" in root)
        assertFalse("ocrModelId" in root)
        val settings = JsonInstant.decodeFromString<Settings>(migrated)
        assertEquals(listOf("模型"), settings.providerGroups)
        assertEquals(Uuid.parse(onlineModel), settings.modelFingerprintModelId)
        assertMigratedSettings(settings)
    }

    @Test
    fun nestedRetiredOverrideIsRemovedWithoutLosingItsProviderWhenVersionAlreadyAdvanced() = runTest {
        val raw = """
            [{"type":"openai","models":[
              {"id":"$onlineModel","modelId":"kept","providerOverwrite":{"type":"gguf"}},
              {"modelId":"other","providerOverwrite":{"type":"google","name":"remote"}}]}]
        """.trimIndent()
        val before = mutablePreferencesOf(SettingsStore.VERSION to 12, SettingsStore.PROVIDERS to raw).toPreferences()

        assertTrue(migration.shouldMigrate(before))
        val after = migration.migrate(before)

        assertEquals(12, after[SettingsStore.VERSION])
        assertFalse(migration.shouldMigrate(after))
        val models = after.toSettings().providers.single().models
        assertEquals(listOf("kept", "other"), models.map { it.modelId })
        assertNull(models[0].providerOverwrite)
        assertTrue(models[1].providerOverwrite is ProviderSetting.Google)
    }

    @Test
    fun stillOwnedIdsAndUnrecognizedTypesArePreserved() = runTest {
        val raw = """
          [{"type":"onnx","id":"$onlineProvider","models":[{"id":"$onlineModel"}]},
           {"type":"openai","id":"$onlineProvider","models":[{"id":"$onlineModel"}]},
           {"type":"future_provider"}]
        """.trimIndent()
        val storedGroups = """ { "$onlineProvider" : "保留" } """
        val rawFavorite = """ [ "$onlineModel" ] """
        val before = mutablePreferencesOf(
            SettingsStore.VERSION to 7,
            SettingsStore.PROVIDERS to raw,
            SettingsStore.PROVIDER_GROUP_ASSIGNMENTS to storedGroups,
            SettingsStore.FAVORITE_MODELS to rawFavorite,
            SettingsStore.SELECT_MODEL to onlineModel,
        ).toPreferences()

        val after = migration.migrate(before)
        val remaining = JsonInstant.parseToJsonElement(after[SettingsStore.PROVIDERS]!!)
        assertEquals(
            JsonArray(JsonInstant.parseToJsonElement(raw).jsonArray.drop(1)),
            remaining,
        )
        assertEquals(storedGroups, after[SettingsStore.PROVIDER_GROUP_ASSIGNMENTS])
        assertEquals(rawFavorite, after[SettingsStore.FAVORITE_MODELS])
        assertEquals(onlineModel, after[SettingsStore.SELECT_MODEL])
    }

    @Test
    fun absentOrBrokenProviderJsonDoesNotRewriteUserData() = runTest {
        for (raw in listOf(null, "not json", "{\"providers\":[]}")) {
            val before = mutablePreferencesOf(SettingsStore.SELECT_MODEL to liteRtModel).apply {
                if (raw != null) this[SettingsStore.PROVIDERS] = raw
            }.toPreferences()
            assertTrue(migration.shouldMigrate(before))
            val after = migration.migrate(before)
            assertEquals(8, after[SettingsStore.VERSION])
            assertEquals(raw, after[SettingsStore.PROVIDERS])
            assertEquals(liteRtModel, after[SettingsStore.SELECT_MODEL])
            assertFalse(migration.shouldMigrate(after))
        }
    }

    private fun assertMigratedSettings(settings: Settings) {
        val provider = settings.providers.single() as ProviderSetting.OpenAI
        assertEquals("GGUF gateway", provider.name)
        assertEquals("http://127.0.0.1:8000/v1", provider.baseUrl)
        val model = provider.models.single()
        val kept = Uuid.parse(onlineModel)
        assertEquals(kept, model.id)
        assertEquals("kept", model.modelId)
        assertNull(model.providerOverwrite)
        assertNull(model.ocrModelId)
        assertEquals(mapOf(onlineProvider to "模型"), settings.providerGroupAssignments)
        assertEquals(listOf(kept), settings.favoriteModels)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.chatModelId)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.fastModelId)
        assertEquals(DEFAULT_AUTO_MODEL_ID, settings.translateModeId)
        assertNull(settings.memoryModelId)
        val (first, second) = settings.assistants
        assertEquals("助手", first.name)
        assertNull(first.chatModelId)
        assertNull(first.dreamingModelId)
        assertTrue(first.heartbeat.enabled)
        assertNull(first.heartbeat.modelId)
        assertEquals(kept, second.chatModelId)
        assertEquals(kept, second.dreamingModelId)
        assertEquals(kept, second.heartbeat.modelId)
    }
}

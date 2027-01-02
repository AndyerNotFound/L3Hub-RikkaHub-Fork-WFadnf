package me.rerere.rikkahub.data.datastore

import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkahub.data.datastore.migration.PreferenceStoreV6Migration
import me.rerere.rikkahub.data.datastore.migration.RetiredFeatureSettings
import me.rerere.rikkahub.data.datastore.migration.SettingsJsonMigrator
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetiredFeatureSettingsTest {
    private fun clean(raw: String) = RetiredFeatureSettings.clean(JsonInstant.parseToJsonElement(raw).jsonObject)

    @Test
    fun `remove only retired display fields while preserving theme effects and unrelated data`() {
        val result = clean("""{
            "advancedAppearanceSetting":{"enableAdvancedAppearance":true,"globalBackground":"upload/old.png"},
            "displaySetting":{"settingsCardLayout":true,"chatMessageBackgroundStyle":"solid","showTopBarBackground":true,
                "enableTopBarBlur":false,"topBarBlurRadius":30,"topBarSurfaceOpacity":0.4,
                "inputBlurRadius":10,"inputSurfaceOpacity":0.3,"userChatBubbleStyleOverrides":{"cornerRadius":2},
                "assistantChatBubbleStyleOverrides":{},"thinkingToolCardStyleOverrides":{},"customizeThinkingToolCards":true,
                "enableBlurEffect":true,"backgroundEffectType":"glass","blurOpacity":0.6,
                "glassOpacity":0.5,"userNickname":"keep","bubbleOpacity":0.8,"chatCustomFontPath":"font.ttf"},
            "themeId":"theme","palette":{"presetId":"ocean"},"unknownFutureField":{"keep":true}
        }""")
        assertFalse("advancedAppearanceSetting" in result.settings)
        val display = result.settings.getValue("displaySetting").jsonObject
        assertEquals(setOf("enableBlurEffect", "backgroundEffectType", "blurOpacity", "glassOpacity", "userNickname", "bubbleOpacity", "chatCustomFontPath"), display.keys)
        assertEquals(JsonPrimitive("glass"), display["backgroundEffectType"])
        assertEquals(JsonPrimitive("theme"), result.settings["themeId"])
        assertTrue("unknownFutureField" in result.settings)
        assertEquals(setOf("upload/old.png"), result.cleanup.backgrounds)
    }

    @Test
    fun `retired identities and model overrides are removed without deleting localhost OpenAI`() {
        val result = clean("""{
            "providers":[
              {"type":"litert","id":"local-provider","models":[{"id":"local-model"}]},
              {"type":"gguf","id":"gguf-provider","models":[{"id":"gguf-model"}]},
              {"type":"onnx","id":"onnx-provider","models":[{"id":"onnx-model"}]},
              {"type":"openai","id":"keep","baseUrl":"http://localhost:8080/v1","apiKey":"test-placeholder",
               "models":[{"id":"good-model","ocrModelId":"local-model"},
                 {"id":"override-model","providerOverwrite":{"type":"gguf","models":[]}},
                 {"id":"nested-model","providerOverwrite":{"type":"openai","models":[
                    {"id":"nested-local","providerOverwrite":{"type":"onnx"}}]}}]},
              {"type":"future-provider","id":"future","models":[]}
            ],
            "chatModelId":"local-model","fastModelId":"gguf-model","memoryModelId":"onnx-model",
            "translateModeId":"override-model","imageGenerationModelId":"good-model","ocrModelId":"nested-local",
            "favoriteModels":["local-model","good-model"],
            "providerGroupAssignments":{"local-provider":"group","keep":"group","unrelated":"other"},
            "assistants":[{"id":"assistant","chatModelId":"local-model","dreamingModelId":"gguf-model",
               "heartbeat":{"enabled":true,"modelId":"onnx-model"},"systemPrompt":"keep"}]
        }""")
        val providers = result.settings.getValue("providers").jsonArray
        assertEquals(listOf(JsonPrimitive("openai"), JsonPrimitive("future-provider")), providers.map { it.jsonObject["type"] })
        assertEquals(setOf("local-model", "gguf-model", "onnx-model", "override-model", "nested-local"), result.cleanup.models)
        val models = providers.first().jsonObject.getValue("models").jsonArray
        assertEquals(listOf(JsonPrimitive("good-model"), JsonPrimitive("nested-model")), models.map { it.jsonObject["id"] })
        assertEquals(JsonNull, models.first().jsonObject["ocrModelId"])
        assertEquals(JsonPrimitive(DEFAULT_AUTO_MODEL_ID.toString()), result.settings["chatModelId"])
        assertEquals(JsonNull, result.settings["memoryModelId"])
        assertEquals(JsonPrimitive("good-model"), result.settings["imageGenerationModelId"])
        assertEquals(JsonArray(listOf(JsonPrimitive("good-model"))), result.settings["favoriteModels"])
        assertEquals(setOf("keep", "unrelated"), result.settings.getValue("providerGroupAssignments").jsonObject.keys)
        val assistant = result.settings.getValue("assistants").jsonArray.single().jsonObject
        assertEquals(JsonNull, assistant["chatModelId"])
        assertEquals(JsonNull, assistant["dreamingModelId"])
        assertEquals(JsonNull, assistant.getValue("heartbeat").jsonObject["modelId"])
        assertEquals(JsonPrimitive("keep"), assistant["systemPrompt"])
    }

    @Test
    fun `shared surviving model ids retain references`() {
        val result = clean("""{"providers":[{"type":"litert","models":[{"id":"shared"}]},
            {"type":"openai","models":[{"id":"shared"}]}],"chatModelId":"shared"}""")
        assertTrue(result.cleanup.models.isEmpty())
        assertEquals(JsonPrimitive("shared"), result.settings["chatModelId"])
    }

    @Test
    fun `datastore migration deletes old key writes v6 and retains unrelated raw fields`() = runTest {
        val preferences = mutablePreferencesOf(
            SettingsStore.VERSION to 5,
            PreferenceStoreV6Migration.LEGACY_APPEARANCE to """{"globalBackground":"upload/a.png"}""",
            SettingsStore.DISPLAY_SETTING to """{"chatMessageBackgroundStyle":"solid","userNickname":"me"}""",
            SettingsStore.PROVIDERS to """[{"type":"litert","id":"p","models":[{"id":"m"}]}]""",
            SettingsStore.SELECT_MODEL to "m",
            SettingsStore.TITLE_PROMPT to "do not touch",
            SettingsStore.ASSISTANTS to "malformed unrelated field",
        )
        val migration = PreferenceStoreV6Migration()
        assertTrue(migration.shouldMigrate(preferences))
        val migrated = migration.migrate(preferences)
        assertEquals(6, migrated[SettingsStore.VERSION] ?: 0)
        assertFalse(PreferenceStoreV6Migration.LEGACY_APPEARANCE in migrated)
        assertEquals("do not touch", migrated[SettingsStore.TITLE_PROMPT])
        assertEquals("malformed unrelated field", migrated[SettingsStore.ASSISTANTS])
        assertEquals(DEFAULT_AUTO_MODEL_ID.toString(), migrated[SettingsStore.SELECT_MODEL])
        assertEquals("[]", migrated[SettingsStore.PROVIDERS])
        assertFalse(migration.shouldMigrate(migrated))
        assertEquals(migrated, migration.migrate(migrated))
        assertTrue(migrated[PreferenceStoreV6Migration.CLEANUP].orEmpty().contains("upload/a.png"))
    }

    @Test
    fun `future data version is never downgraded and malformed appearance cannot reset settings`() = runTest {
        val migrated = PreferenceStoreV6Migration().migrate(mutablePreferencesOf(
            SettingsStore.VERSION to 10,
            PreferenceStoreV6Migration.LEGACY_APPEARANCE to "malformed",
            SettingsStore.THEME_ID to "kept",
        ))
        assertEquals(10, migrated[SettingsStore.VERSION] ?: 0)
        assertEquals("kept", migrated[SettingsStore.THEME_ID])
        assertFalse(PreferenceStoreV6Migration.LEGACY_APPEARANCE in migrated)
    }

    @Test
    fun `conversation config removes only the obsolete model binding and preserves all other values`() {
        val raw = """{"chatModelId":"retired","reasoningLevel":"high","enabledSkills":["keep"],"unknown":42}"""
        val migrated = RetiredFeatureSettings.cleanConversationConfig(raw, setOf("retired"))
        val fields = JsonInstant.parseToJsonElement(migrated).jsonObject
        assertEquals(JsonNull, fields["chatModelId"])
        assertEquals(JsonPrimitive("high"), fields["reasoningLevel"])
        assertEquals(JsonPrimitive(42), fields["unknown"])
        assertEquals(migrated, RetiredFeatureSettings.cleanConversationConfig(migrated, setOf("retired")))
        assertEquals(raw, RetiredFeatureSettings.cleanConversationConfig(raw, setOf("other")))
        assertEquals("malformed", RetiredFeatureSettings.cleanConversationConfig("malformed", setOf("retired")))
    }

    @Test
    fun `retired media type does not block backup restore or remove matching chat providers`() {
        val raw = """{
            "providers":[{"type":"openai","name":"APIMart"}],
            "mediaGenerationProviders":[{"type":"apimart","name":"renamed"},{"type":"openai","name":"kept"}]
        }"""
        val migrated = SettingsJsonMigrator.migrate(raw)
        val settings = JsonInstant.decodeFromString<Settings>(migrated)
        assertEquals("APIMart", settings.providers.single().name)
        assertEquals("kept", settings.mediaGenerationProviders.single().name)
        assertEquals(migrated, SettingsJsonMigrator.migrate(migrated))
    }

    @Test
    fun `backup migration stages cleanup durably and export never recreates retired settings`() {
        val raw = """{"advancedAppearanceSetting":{"globalBackground":"upload/a.png"},
            "displaySetting":{"userNickname":"kept","chatMessageBackgroundStyle":"future"},
            "providers":[{"type":"litert","models":[{"id":"m"}]},{"type":"openai","name":"kept"}],
            "launchCount":42,"appLanguageTag":"zh-CN"}"""
        val migrated = SettingsJsonMigrator.migrate(raw)
        assertEquals(migrated, SettingsJsonMigrator.migrate(migrated))
        val root = JsonInstant.parseToJsonElement(migrated).jsonObject
        assertEquals(JsonPrimitive(42), root["launchCount"])
        assertEquals(setOf("upload/a.png"), RetiredFeatureSettings.cleanupOf(root).backgrounds)
        val settings = JsonInstant.decodeFromString<Settings>(migrated)
        assertEquals("kept", settings.displaySetting.userNickname)
        assertEquals(1, settings.providers.size)
        val exported = JsonInstant.parseToJsonElement(JsonInstant.encodeToString(settings)).jsonObject
        assertFalse("advancedAppearanceSetting" in exported)
        assertFalse(RetiredFeatureSettings.CLEANUP_KEY in exported)
        assertFalse("chatMessageBackgroundStyle" in exported.getValue("displaySetting").jsonObject)
    }
}

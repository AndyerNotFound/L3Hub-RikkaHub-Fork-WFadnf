package me.rerere.rikkahub.ui.pages.setting.components

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.CustomHeader
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderGuard
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.QuotaQuery
import me.rerere.ai.provider.supportsBuiltInTool
import me.rerere.rikkahub.ui.components.ui.decodeProviderSetting
import me.rerere.rikkahub.ui.components.ui.encodeForShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderEditorTypeTest {
    @Test
    fun `editor offers Responses alongside the existing protocol types`() {
        assertEquals(
            listOf("OpenAI", "Responses", "Google", "Claude"),
            ProviderEditorType.entries.map { it.displayName },
        )
    }

    @Test
    fun `legacy response flag selects the matching editor type`() {
        assertEquals(ProviderEditorType.OPENAI, ProviderSetting.OpenAI().editorType)
        assertEquals(
            ProviderEditorType.RESPONSE,
            ProviderSetting.OpenAI(useResponseApi = true).editorType,
        )
        assertEquals(ProviderEditorType.GOOGLE, ProviderSetting.Google().editorType)
        assertEquals(ProviderEditorType.CLAUDE, ProviderSetting.Claude().editorType)
    }

    @Test
    fun `selecting the current editor type returns the same instance`() {
        val providers = listOf(
            ProviderSetting.OpenAI(),
            ProviderSetting.OpenAI(useResponseApi = true),
            ProviderSetting.Google(),
            ProviderSetting.Claude(),
        )
        providers.forEach { provider ->
            assertSame(provider, provider.withEditorType(provider.editorType))
        }
    }

    @Test
    fun `switching OpenAI and Response changes only the protocol flag`() {
        val original = configuredOpenAI()

        val response = original.withEditorType(ProviderEditorType.RESPONSE) as ProviderSetting.OpenAI
        assertEquals(original.copy(useResponseApi = true), response)
        assertFalse(original.useResponseApi)

        val completions = response.withEditorType(ProviderEditorType.OPENAI) as ProviderSetting.OpenAI
        assertEquals(original, completions)
        assertTrue(response.useResponseApi)
    }

    @Test
    fun `switching protocols never rewrites an OpenAI base URL or its custom paths`() {
        listOf(
            "https://api.openai.com/proxy/v1?region=custom",
            "https://gateway.example.com/vendor/v1beta/",
            "https://gateway.example.com/nonstandard",
            "not-a-url",
        ).forEach { baseUrl ->
            val original = configuredOpenAI().copy(baseUrl = baseUrl)
            val response = original.withEditorType(ProviderEditorType.RESPONSE) as ProviderSetting.OpenAI
            assertEquals(original.copy(useResponseApi = true), response)
            assertEquals(original, response.withEditorType(ProviderEditorType.OPENAI))
        }
    }

    @Test
    fun `other API key types convert to Response with credentials and common settings intact`() {
        val original = configuredOpenAI()
        listOf(ProviderSetting.Google::class, ProviderSetting.Claude::class).forEach { target ->
            val source = original.convertTo(target) as ProviderSetting.ApiKey
            val response = source.withEditorType(ProviderEditorType.RESPONSE) as ProviderSetting.OpenAI

            assertEquals(ProviderEditorType.RESPONSE, response.editorType)
            assertTrue(response.useResponseApi)
            assertEquals("https://gateway.example.com/api/v1", response.baseUrl)
            assertEquals("/responses", response.responsesPath)
            assertEquals(source.id, response.id)
            assertEquals(source.name, response.name)
            assertEquals(source.enabled, response.enabled)
            assertEquals(source.models, response.models)
            assertEquals(source.customHeaders, response.customHeaders)
            assertEquals(source.apiKey, response.apiKey)
            assertEquals(source.disabledApiKeys, response.disabledApiKeys)
            assertEquals(source.apiKeyLabels, response.apiKeyLabels)
            assertEquals(source.quotaQuery, response.quotaQuery)
            assertEquals(source.guard, response.guard)
            assertEquals(source.builtIn, response.builtIn)
            assertSame(source.description, response.description)
            assertSame(source.shortDescription, response.shortDescription)
        }
    }

    @Test
    fun `official providers use the OpenAI default endpoint when converted to Response`() {
        listOf(ProviderSetting.Google(), ProviderSetting.Claude()).forEach { source ->
            val response = source.withEditorType(ProviderEditorType.RESPONSE) as ProviderSetting.OpenAI
            assertEquals(ProviderSetting.OpenAI().baseUrl, response.baseUrl)
            assertTrue(response.useResponseApi)
        }
    }

    @Test
    fun `Response converts to every other protocol with the correct selection`() {
        val response = configuredOpenAI().copy(useResponseApi = true)
        ProviderEditorType.entries.filter { it != ProviderEditorType.RESPONSE }.forEach { type ->
            val converted = response.withEditorType(type)
            assertEquals(type, converted.editorType)
            assertEquals(response.id, converted.id)
            assertEquals(response.models, converted.models)
            assertEquals(response.apiKey, converted.apiKey)
            assertEquals(response.quotaQuery, converted.quotaQuery)
            assertEquals(response.guard, converted.guard)
        }
    }

    @Test
    fun `old stored Response settings need no migration to select Response`() {
        val legacy = """{"type":"openai","useResponseApi":true,"responsesPath":"/custom/responses"}"""
        val restored = Json.decodeFromString(ProviderSetting.serializer(), legacy) as ProviderSetting.OpenAI

        assertEquals(ProviderEditorType.RESPONSE, restored.editorType)
        assertEquals("/custom/responses", restored.responsesPath)
    }

    @Test
    fun `Response keeps the existing serialized discriminator and flag on round trip`() {
        val response = configuredOpenAI().withEditorType(ProviderEditorType.RESPONSE)
        val encoded = Json.encodeToString(ProviderSetting.serializer(), response)
        val fields = Json.parseToJsonElement(encoded).jsonObject
        assertEquals("openai", fields.getValue("type").jsonPrimitive.content)
        assertTrue(fields.getValue("useResponseApi").jsonPrimitive.boolean)

        val restored = Json.decodeFromString(ProviderSetting.serializer(), encoded) as ProviderSetting.OpenAI
        assertEquals(ProviderEditorType.RESPONSE, restored.editorType)
        assertEquals(response.id, restored.id)
        assertEquals(response.models, restored.models)
        assertEquals(response.guard, restored.guard)
        assertEquals(response.quotaQuery, restored.quotaQuery)
        assertEquals("/custom/responses", restored.responsesPath)
        assertEquals("/custom/chat", restored.chatCompletionsPath)
    }

    @Test
    fun `sharing Response retains its protocol and endpoint`() {
        val response = configuredOpenAI().withEditorType(ProviderEditorType.RESPONSE)
        val restored = decodeProviderSetting(response.encodeForShare()) as ProviderSetting.OpenAI

        assertEquals(ProviderEditorType.RESPONSE, restored.editorType)
        assertEquals(response.id, restored.id)
        assertEquals(response.baseUrl, restored.baseUrl)
        assertEquals(response.apiKey, restored.apiKey)
        assertEquals("/custom/responses", restored.responsesPath)
    }

    @Test
    fun `Response selection enables response-only built-in tools and OpenAI disables them`() {
        val response = configuredOpenAI().withEditorType(ProviderEditorType.RESPONSE)
        assertTrue(response.supportsBuiltInTool(BuiltInTools.Search))
        assertTrue(response.supportsBuiltInTool(BuiltInTools.ImageGeneration))
        assertFalse(response.supportsBuiltInTool(BuiltInTools.UrlContext))

        val completions = response.withEditorType(ProviderEditorType.OPENAI)
        assertFalse(completions.supportsBuiltInTool(BuiltInTools.Search))
        assertFalse(completions.supportsBuiltInTool(BuiltInTools.ImageGeneration))
    }

    private fun configuredOpenAI() = ProviderSetting.OpenAI(
        enabled = false,
        name = "Custom Provider",
        models = listOf(Model(modelId = "custom-model", displayName = "Custom Model")),
        quotaQuery = QuotaQuery(enabled = true, url = "{{baseUrl}}/credits", resultPath = "data.balance"),
        customHeaders = listOf(CustomHeader("X-Test", "test-header")),
        builtIn = true,
        apiKey = "test-key-a\ntest-key-b",
        disabledApiKeys = listOf("test-key-b"),
        apiKeyLabels = mapOf("test-key-a" to "Primary", "test-key-b" to "Backup"),
        baseUrl = "https://gateway.example.com/api/v1",
        chatCompletionsPath = "/custom/chat",
        responsesPath = "/custom/responses",
        includeHistoryReasoning = false,
        guard = ProviderGuard(rpmLimit = 12, tpmLimit = 345, quotaRefreshSeconds = 90),
    )
}

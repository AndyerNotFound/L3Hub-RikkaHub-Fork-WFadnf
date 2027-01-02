package me.rerere.rikkahub.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpstreamCompatTest {
    private fun downgrade(json: String) =
        Json.parseToJsonElement(UpstreamCompat.downgradeSettings(json)).jsonObject

    private val settings = """
        {
          "themeId": "minimal",
          "backgroundEffectType": "off",
          "providers": [
            {
              "type": "openai",
              "models": [
                {"type": "CHAT", "id": "chat"},
                {"type": "OCR", "id": "ocr"}
              ]
            },
            {"type": "gguf", "models": [{"type": "CHAT", "id": "local"}]}
          ],
          "assistants": [
            {
              "reasoningLevel": "ultra",
              "name": "a",
              "localTools": [{"type": "time_info"}, {"type": "sub_agent"}],
              "avatar": {"type": "me.rerere.rikkahub.data.model.Avatar.Video", "url": "/a.mp4"}
            },
            {
              "reasoningLevel": "auto",
              "name": "b",
              "localTools": [{"type": "sub_agent"}],
              "avatar": {"type": "me.rerere.rikkahub.data.model.Avatar.Image", "url": "/a.png"}
            }
          ],
          "someFutureForkKey": "kept-as-is"
        }
    """.trimIndent()

    @Test
    fun `maps display and reasoning settings without editing user JSON`() {
        val json = downgrade(
            """{
                "fastModelReasoningLevel":"minimal", "memoryModelReasoningLevel":"ultra", "launchCount":7,
                "displaySetting":{"userAvatar":{"type":"me.rerere.rikkahub.data.model.Avatar.Video"},
                    "backgroundEffectType":"off", "enableBlurEffect":true},
                "assistants":[{"backgroundIsVideo":true,"background":"clip.mp4",
                    "localTools":[{"type":"todo"},{"type":"phone_use"}]}],
                "custom":{"reasoningLevel":"ultra","avatar":"unchanged"}
            }"""
        )
        assertEquals("low", json["fastModelReasoningLevel"]!!.jsonPrimitive.content)
        assertEquals("max", json["memoryModelReasoningLevel"]!!.jsonPrimitive.content)
        assertEquals("7", json["launchCount"].toString())
        val display = json["displaySetting"]!!.jsonObject
        assertEquals("blur", display["backgroundEffectType"]!!.jsonPrimitive.content)
        assertEquals("false", display["enableBlurEffect"].toString())
        assertEquals(
            "me.rerere.rikkahub.data.model.Avatar.Dummy",
            display["userAvatar"]!!.jsonObject["type"]!!.jsonPrimitive.content,
        )
        val assistant = json["assistants"]!!.jsonArray.single().jsonObject
        assertFalse("background" in assistant)
        val tool = assistant["localTools"]!!.jsonArray.single().jsonObject
        assertEquals("phone_use", tool["type"]!!.jsonPrimitive.content)
        assertEquals("ultra", json["custom"]!!.jsonObject["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals("unchanged", json["custom"]!!.jsonObject["avatar"]!!.jsonPrimitive.content)
    }

    @Test
    fun `filters modalities and nested providers and keeps DeepSeek speech endpoints usable`() {
        val result = downgrade(
            """{
              "providers":[{"type":"deepseek-account"},{"type":"openai","models":[
                {"inputModalities":["TEXT","AUDIO","IMAGE","VIDEO"],"outputModalities":["AUDIO"],
                 "providerOverwrite":{"type":"deepseek-account"}},
                {"type":"IMAGE","providerOverwrite":{"type":"chatgpt","credential":{},"models":[{"type":"OCR"}]}}
              ]}],
              "asrProviders":[{"type":"deepseek","baseUrl":"https://example.org/v1/"}],
              "ttsProviders":[{"type":"deepseek","baseUrl":"https://example.org/proxy/v1"},
                              {"type":"other","baseUrl":"https://example.org/v1"}]
            }"""
        )
        val models = result["providers"]!!.jsonArray.single().jsonObject["models"]!!.jsonArray
        assertEquals(2, models.size)
        val inputs = models[0].jsonObject["inputModalities"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("TEXT", "IMAGE"), inputs)
        assertEquals("TEXT", models[0].jsonObject["outputModalities"]!!.jsonArray.single().jsonPrimitive.content)
        assertFalse("providerOverwrite" in models[0].jsonObject)
        val nested = models[1].jsonObject["providerOverwrite"]!!.jsonObject
        assertFalse("credential" in nested)
        assertTrue(nested["models"]!!.jsonArray.isEmpty())
        val speech = listOf("asrProviders", "ttsProviders").flatMap { result[it]!!.jsonArray }
        assertEquals(
            listOf("https://example.org", "https://example.org/proxy", "https://example.org/v1"),
            speech.map { it.jsonObject["baseUrl"]!!.jsonPrimitive.content },
        )
    }

    @Test
    fun `projects local and remote bindings in both assistants and conversations`() {
        val workspaces = UpstreamWorkspaces(setOf("local", "second"))
        val config = """{"workspaceId":"ssh","workspaceIds":["ssh","local","second","box"],"reasoningLevel":"ultra"}"""
        val settings = Json.parseToJsonElement("""{"assistants":[$config]}""").jsonObject
        val converted = Json.parseToJsonElement(UpstreamCompat.downgradeSettings(settings, workspaces)).jsonObject
        val assistant = converted["assistants"]!!.jsonArray.single().jsonObject
        assertFalse("workspaceIds" in assistant)
        assertEquals("local", assistant["workspaceId"]!!.jsonPrimitive.content)
        assertEquals(listOf("ssh", "box"), assistant["extraWorkspaceIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        val (projected, cwd) = workspaces.conversation(config, emptyList(), "old", """{"local":"new"}""", null)
        assertEquals(assistant, Json.parseToJsonElement(projected))
        assertEquals("max", assistant["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals("new", cwd)
        assertEquals("", workspaces.conversation(config, emptyList(), "old", "", null).second)
        val folder = workspaces.conversation(config, listOf("box"), "", "", null)
        assertEquals("box", Json.parseToJsonElement(folder.first).jsonObject["workspaceId"]!!.jsonPrimitive.content)
        assertEquals("" to "", workspaces.conversation("", emptyList(), "", "", null))
    }

    @Test
    fun `old conversations inherit secondary bindings but not the entire assistant`() {
        val assistant = Json.parseToJsonElement(
            """{"workspaceIds":["one","two"],"name":"helper","reasoningLevel":"ultra"}"""
        ).jsonObject
        val workspaces = UpstreamWorkspaces()
        val (config, cwd) = workspaces.conversation(
            """{"workspaceId":"one","workspaceIds":[]}""", emptyList(), "project", "", assistant,
        )
        val fields = Json.parseToJsonElement(config).jsonObject
        assertEquals("two", fields["extraWorkspaceIds"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("project", cwd)
        val folder = workspaces.conversation("", listOf("two"), "", "", assistant)
        val bound = Json.parseToJsonElement(folder.first).jsonObject
        assertFalse("name" in bound)
        assertEquals("two", bound["workspaceId"]!!.jsonPrimitive.content)
        assertEquals("max", bound["reasoningLevel"]!!.jsonPrimitive.content)
    }

    @Test
    fun `disabled provider keys never become active in the original app`() {
        val result = downgrade(
            """{"providers":[{"type":"openai","apiKey":"first,second","disabledApiKeys":["first"],
                 "apiKeyLabels":{"first":"old"},"models":[{"type":"CHAT","apiKeys":["first"]}]}]}"""
        )
        val provider = result["providers"]!!.jsonArray.single().jsonObject
        assertEquals("second", provider["apiKey"]!!.jsonPrimitive.content)
        assertFalse(provider.toString().contains("first"))
    }

    @Test
    fun `drops providers the original build cannot deserialize`() {
        val providers = downgrade(settings)["providers"]!!.jsonArray
        assertEquals(1, providers.size)
        assertEquals("openai", providers[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `drops ocr models and keeps the rest`() {
        val models = downgrade(settings)["providers"]!!.jsonArray[0].jsonObject["models"]!!.jsonArray
        assertEquals(1, models.size)
        assertEquals("chat", models[0].jsonObject["id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `maps enum values the original build does not have`() {
        val json = downgrade(
            settings.replace("\"ultra\"", "\"minimal\"")
        )
        assertEquals("low", json["assistants"]!!.jsonArray[0].jsonObject["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals("blur", json["backgroundEffectType"]!!.jsonPrimitive.content)
    }

    @Test
    fun `drops local tools the original does not know`() {
        val assistants = downgrade(settings)["assistants"]!!.jsonArray
        val first = assistants[0].jsonObject["localTools"]!!.jsonArray
        assertEquals(1, first.size)
        assertEquals("time_info", first[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(0, assistants[1].jsonObject["localTools"]!!.jsonArray.size)
    }

    @Test
    fun `keeps sub-agent models as an unknown key the original can ignore`() {
        val json = downgrade("""{"subAgentModelIds":["00000000-0000-0000-0000-000000000001"]}""")
        assertEquals(
            "00000000-0000-0000-0000-000000000001",
            json["subAgentModelIds"]!!.jsonArray.single().jsonPrimitive.content,
        )
    }

    @Test
    fun `replaces video avatars with the empty one`() {
        val assistants = downgrade(settings)["assistants"]!!.jsonArray
        assertEquals(
            "me.rerere.rikkahub.data.model.Avatar.Dummy",
            assistants[0].jsonObject["avatar"]!!.jsonObject["type"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "me.rerere.rikkahub.data.model.Avatar.Image",
            assistants[1].jsonObject["avatar"]!!.jsonObject["type"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `keeps unknown fork keys for the original to ignore`() {
        assertEquals("kept-as-is", downgrade(settings)["someFutureForkKey"]!!.jsonPrimitive.content)
        assertEquals("minimal", downgrade(settings)["themeId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `rewrites attachment paths to the original files dir`() {
        val rewritten = UpstreamCompat.downgradeSettings(
            """{"background":"/data/user/0/com.rikkahub.l3hub.wfadnf/files/upload/a.png"}"""
        )
        assertTrue(rewritten, rewritten.contains("/data/user/0/me.rerere.rikkahub/files/upload/a.png"))
        assertFalse(rewritten, rewritten.contains("com.rikkahub.l3hub.wfadnf"))
    }

    @Test
    fun `leaves other apps paths alone`() {
        val text = """{"tool":"/data/data/com.termux/files/usr/bin/bash"}"""
        assertEquals(text, UpstreamCompat.downgradeSettings(text))
    }
}

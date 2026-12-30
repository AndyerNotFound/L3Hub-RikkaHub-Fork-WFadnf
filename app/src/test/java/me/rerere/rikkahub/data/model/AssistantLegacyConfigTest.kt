package me.rerere.rikkahub.data.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.toolNames
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantLegacyConfigTest {
    @Test
    fun `old sub agent dispatch switch stays enabled without legacy role fields`() {
        val legacy = """
            {
              "name": "archive",
              "isSubAgent": true,
              "allowedSubAgentIds": [],
              "localTools": [
                {"type": "sub_agent"},
                {"type": "time_info"}
              ]
            }
        """.trimIndent()

        val assistants = JsonInstant.decodeFromString<List<Assistant>>("[$legacy]")
        val assistant = assistants.single()
        val reencoded = JsonInstant.encodeToString(assistants)

        assertEquals("archive", assistant.name)
        assertEquals(
            listOf(LocalToolOption.SubAgent, LocalToolOption.TimeInfo),
            assistant.localTools,
        )
        assertTrue(reencoded.contains("\"sub_agent\""))
        assertFalse(reencoded.contains("isSubAgent"))
        assertFalse(reencoded.contains("allowedSubAgentIds"))
    }

    @Test
    fun `new dispatch switch round-trips without restoring legacy role settings`() {
        val assistant = Assistant(
            name = "main",
            localTools = listOf(LocalToolOption.TimeInfo, LocalToolOption.SubAgent),
        )

        val encoded = JsonInstant.encodeToString(assistant)
        val decoded = JsonInstant.decodeFromString<Assistant>(encoded)

        assertEquals(
            listOf(LocalToolOption.TimeInfo, LocalToolOption.SubAgent),
            decoded.localTools,
        )
        assertEquals(
            listOf("send_subagent", "stop_subagent", "patch_subagent", "review_subagent"),
            LocalToolOption.SubAgent.toolNames(),
        )
        assertFalse(encoded.contains("isSubAgent"))
        assertFalse(encoded.contains("allowedSubAgentIds"))
    }

    @Test
    fun `legacy conversation delegation metadata is ignored`() {
        val config = JsonInstant.decodeFromString<ConversationConfig>(
            """{"enableWebSearch":true,"bridgeDelegation":{"mode":"legacy"}}"""
        )

        assertTrue(config.enableWebSearch)
    }
}

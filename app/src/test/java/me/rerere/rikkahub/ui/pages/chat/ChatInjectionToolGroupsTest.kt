package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.data.ai.ChatRequestPreview
import me.rerere.rikkahub.data.ai.ChatRequestPreviewTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class ChatInjectionToolGroupsTest {
    private val first = Uuid.random()
    private val second = Uuid.random()

    private fun tool(server: Uuid?, name: String, description: String) = ChatRequestPreviewTool(
        name = "mcp__same__${name}",
        description = description,
        parameters = null,
        instructions = "",
        mcpServerId = server,
    )

    private fun groups(vararg tools: ChatRequestPreviewTool) = groupInjectionTools(
        preview = ChatRequestPreview(systemPrompt = "", tools = tools.toList(), injections = emptyList()),
        localOptions = emptyList(),
    )

    @Test
    fun sameServerNameDoesNotMergeCards() {
        val left = tool(first, "read__meta", "first")
        val right = tool(second, "write", "second")
        val cards = groups(right, left)
        assertEquals(listOf(left), cards[first])
        assertEquals(listOf(right), cards[second])
    }

    @Test
    fun identicalFullNamesKeepEachServersOwnDescription() {
        val left = tool(first, "read", "first")
        val right = tool(second, "read", "second")
        val cards = groups(left, right)
        assertEquals(listOf(left), cards[first])
        assertEquals(listOf(right), cards[second])
        assertEquals(cards, groups(right, left))
    }

    @Test
    fun refreshingThenRemovingOneServerPreservesTheOtherCard() {
        val left = tool(first, "read", "first")
        val right = tool(second, "read", "second")
        val initial = groups(left, right)
        val refreshed = groups(right, left.copy(description = "changed"))
        assertEquals(initial[second], refreshed[second])
        val remaining = groups(right)
        assertNull(remaining[first])
        assertEquals(initial[second], remaining[second])
    }

    @Test
    fun missingOriginFallsBackToOtherRatherThanGuessingByName() {
        val known = tool(first, "read", "known")
        val unknown = tool(null, "read", "unknown")
        val cards = groups(known, unknown)
        assertEquals(listOf(known), cards[first])
        assertEquals(listOf(unknown), cards[null])
    }
}

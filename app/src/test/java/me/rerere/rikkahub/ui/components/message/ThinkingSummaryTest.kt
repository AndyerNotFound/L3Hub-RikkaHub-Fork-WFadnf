package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThinkingSummaryTest {
    @Test
    fun `streaming arguments stay in place but the next invocation rolls`() {
        val tool = UIMessagePart.Tool(toolCallId = "a", toolName = "lookup", input = "{}")
        val first = ThinkingStep.ToolStep(tool)
        val updated = ThinkingStep.ToolStep(tool.copy(input = "{\"page\":2}"))
        assertEquals(summaryPhase(0, first), summaryPhase(0, updated))
        assertNotEquals(summaryPhase(0, first), summaryPhase(1, first))
        assertNotEquals(summaryPhase(0, first), summaryPhase(0, null))
    }

    @Test
    fun `successive finished steps have distinct summaries`() {
        assertNotEquals(summaryPhase(0, null), summaryPhase(1, null))
    }
}

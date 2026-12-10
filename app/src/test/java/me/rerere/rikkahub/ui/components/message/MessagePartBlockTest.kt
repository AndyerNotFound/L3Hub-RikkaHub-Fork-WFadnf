package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class MessagePartBlockTest {
    private fun reasoning(text: String, atMillis: Long) = UIMessagePart.Reasoning(
        reasoning = text,
        createdAt = Instant.fromEpochMilliseconds(atMillis),
        finishedAt = Instant.fromEpochMilliseconds(atMillis),
    )

    private fun stepsOf(block: MessagePartBlock): List<ThinkingStep> =
        (block as MessagePartBlock.ThinkingBlock).steps

    @Test
    fun `blank text does not break a thinking block`() {
        val blocks = listOf(
            reasoning("第一段", 1_000),
            UIMessagePart.Text("   "),
            reasoning("第二段", 2_000),
        ).groupMessageParts()

        assertEquals(1, blocks.size)
        assertEquals(2, stepsOf(blocks.single()).size)
    }

    @Test
    fun `adjacent thinking blocks merge into one`() {
        val blocks = listOf(
            MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(reasoning("一", 1_000)))),
            MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(reasoning("二", 2_000)))),
        ).mergeAdjacentThinkingBlocks()

        assertEquals(1, blocks.size)
        assertEquals(
            listOf("一", "二"),
            stepsOf(blocks.single()).map { (it as ThinkingStep.ReasoningStep).reasoning.reasoning },
        )
    }

    @Test
    fun `thinking blocks separated by body text stay apart`() {
        val blocks = listOf(
            MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(reasoning("一", 1_000)))),
            MessagePartBlock.ContentBlock(UIMessagePart.Text("正文"), 1),
            MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(reasoning("二", 2_000)))),
        ).mergeAdjacentThinkingBlocks()

        assertEquals(3, blocks.size)
    }

    @Test
    fun `merging keeps step order and leaves other blocks alone`() {
        val tool = UIMessagePart.Tool(toolCallId = "call-1", toolName = "search_web", input = "{}")
        val blocks = listOf(
            MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(reasoning("一", 1_000)))),
            MessagePartBlock.ThinkingBlock(
                listOf(
                    ThinkingStep.ToolStep(tool),
                    ThinkingStep.ReasoningStep(reasoning("二", 2_000)),
                )
            ),
        ).mergeAdjacentThinkingBlocks()

        assertEquals(1, blocks.size)
        val steps = stepsOf(blocks.single())
        assertTrue(steps[0] is ThinkingStep.ReasoningStep)
        assertTrue(steps[1] is ThinkingStep.ToolStep)
        assertTrue(steps[2] is ThinkingStep.ReasoningStep)
    }
}

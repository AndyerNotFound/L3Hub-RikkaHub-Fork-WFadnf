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

    @Test
    fun `adjacent reasoning and tools keep order across streaming placeholders`() {
        val first = reasoning("一", 1_000)
        val second = reasoning("二", 2_000)
        val tool = UIMessagePart.Tool("call-1", "search_web", "{}")
        val blocks = listOf(
            first, second, UIMessagePart.Text(""), tool, UIMessagePart.Text("\n\t"),
        ).groupMessageParts()

        assertEquals(
            listOf(ThinkingStep.ReasoningStep(first), ThinkingStep.ReasoningStep(second), ThinkingStep.ToolStep(tool)),
            stepsOf(blocks.single()),
        )
    }

    @Test
    fun `body and successful chart split the chain at original indices`() {
        val first = reasoning("一", 1_000)
        val second = reasoning("二", 2_000)
        val third = reasoning("三", 3_000)
        val body = UIMessagePart.Text("正文")
        val chart = UIMessagePart.Tool(
            toolCallId = "chart",
            toolName = CHART_DISPLAY_TOOL_NAME,
            input = "{}",
            output = listOf(UIMessagePart.Text("""{"success":true}""")),
        )
        val blocks = listOf(first, UIMessagePart.Text(""), body, second, chart, third)
            .groupMessageParts().mergeAdjacentThinkingBlocks()

        assertEquals(
            listOf(
                MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(first))),
                MessagePartBlock.ContentBlock(body, 2),
                MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(second))),
                MessagePartBlock.ChartBlock(chart, 4),
                MessagePartBlock.ThinkingBlock(listOf(ThinkingStep.ReasoningStep(third))),
            ),
            blocks,
        )
    }

    @Test
    fun `pending and failed charts stay in the chain`() {
        val pending = UIMessagePart.Tool("pending", CHART_DISPLAY_TOOL_NAME, "{}")
        val failed = pending.copy(
            toolCallId = "failed",
            output = listOf(UIMessagePart.Text("""{"success":false}""")),
        )
        val blocks = listOf(pending, failed).groupMessageParts()

        assertEquals(listOf(ThinkingStep.ToolStep(pending), ThinkingStep.ToolStep(failed)), stepsOf(blocks.single()))
    }
}

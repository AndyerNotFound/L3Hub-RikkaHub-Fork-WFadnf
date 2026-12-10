package me.rerere.rikkahub.utils

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class ThinkingTagNormalizerTest {
    private val startedAt = Instant.fromEpochMilliseconds(1_700_000_000_000)
    private val finishedAt = Instant.fromEpochMilliseconds(1_700_000_009_000)

    private fun text(value: String) = UIMessagePart.Text(value)

    private fun List<UIMessagePart>.texts(): List<String> =
        filterIsInstance<UIMessagePart.Text>().map { it.text }

    private fun List<UIMessagePart>.reasonings(): List<String> =
        filterIsInstance<UIMessagePart.Reasoning>().map { it.reasoning }

    private fun List<UIMessagePart>.normalize(): List<UIMessagePart> =
        restoreInlineThinkingTags(startedAt = startedAt, finishedAt = finishedAt)

    @Test
    fun `keeps parts untouched when there is no thinking tag`() {
        val parts = listOf(text("正文"), text("再来一段"))
        assertEquals(parts, parts.normalize())
    }

    @Test
    fun `keeps parts untouched when the body only mentions the word`() {
        // 正文里正常出现的英文单词不该被当成标记，也不该顺手 trim 掉首尾空白
        val parts = listOf(text("  I think this works  "))
        assertEquals(parts, parts.normalize())
    }

    @Test
    fun `moves closed thinking block into reasoning`() {
        val result = listOf(text("<thinking>先想一下</thinking>然后回答")).normalize()

        assertEquals(listOf("先想一下"), result.reasonings())
        assertEquals(listOf("然后回答"), result.texts())
    }

    @Test
    fun `keeps text before the tag in the body`() {
        val result = listOf(text("前言\n\n<thinking>推理</thinking>\n\n结论")).normalize()

        assertEquals(listOf("推理"), result.reasonings())
        assertEquals(listOf("前言", "结论"), result.texts())
    }

    @Test
    fun `unclosed thinking swallows the rest of the part`() {
        val result = listOf(text("<thinking>只有开头，没有收尾")).normalize()

        assertEquals(listOf("只有开头，没有收尾"), result.reasonings())
        assertTrue(result.texts().isEmpty())
    }

    @Test
    fun `unclosed thinking continues into the next text part`() {
        val result = listOf(
            text("<thinking>第一段"),
            text("第二段"),
            text("</thinking>正文"),
        ).normalize()

        assertEquals(listOf("第一段第二段"), result.reasonings())
        assertEquals(listOf("正文"), result.texts())
    }

    @Test
    fun `thinking stops at a non text part`() {
        val tool = UIMessagePart.Tool(
            toolCallId = "call-1",
            toolName = "search_web",
            input = "{}",
        )
        val result = listOf(text("<thinking>想一想"), tool).normalize()

        assertEquals(listOf("想一想"), result.reasonings())
        assertEquals(listOf(tool), result.filterIsInstance<UIMessagePart.Tool>())
    }

    @Test
    fun `strips a lone closing tag`() {
        val result = listOf(text("</thinking>只剩正文")).normalize()

        assertEquals(listOf("只剩正文"), result.texts())
        assertTrue(result.reasonings().isEmpty())
    }

    @Test
    fun `accepts thought spelling and spaced tags`() {
        val result = listOf(text("< thought >思路< / thought >答")).normalize()

        assertEquals(listOf("思路"), result.reasonings())
        assertEquals(listOf("答"), result.texts())
    }

    @Test
    fun `handles several blocks in one text part`() {
        val result = listOf(
            text("<thinking>一</thinking>中间<thinking>二</thinking>尾巴"),
        ).normalize()

        assertEquals(listOf("一", "二"), result.reasonings())
        assertEquals(listOf("中间", "尾巴"), result.texts())
    }

    @Test
    fun `extracted reasoning follows the message timestamps`() {
        val result = listOf(text("<thinking>想一想</thinking>正文")).normalize()

        val reasoning = result.filterIsInstance<UIMessagePart.Reasoning>().single()
        // 界面按 createdAt 给思考步骤做 key：时间戳必须来自消息本身，不能是「此刻」。
        // 第一块只错开 1ms，用来避开同一条消息里已有的思考
        assertEquals(startedAt + 1.milliseconds, reasoning.createdAt)
        assertEquals(finishedAt + 1.milliseconds, reasoning.finishedAt)
    }

    @Test
    fun `gives every extracted reasoning a distinct createdAt`() {
        val result = listOf(text("<thinking>一</thinking>中间<thinking>二</thinking>尾巴")).normalize()

        val createdAts = result.filterIsInstance<UIMessagePart.Reasoning>().map { it.createdAt }
        assertEquals(2, createdAts.size)
        assertEquals(createdAts.distinct().size, createdAts.size)
    }

    @Test
    fun `streaming message leaves the extracted reasoning unfinished`() {
        val result = listOf(text("<thinking>还在写"))
            .restoreInlineThinkingTags(startedAt = startedAt, finishedAt = null)

        val reasoning = result.filterIsInstance<UIMessagePart.Reasoning>().single()
        assertNull(reasoning.finishedAt)
    }
}

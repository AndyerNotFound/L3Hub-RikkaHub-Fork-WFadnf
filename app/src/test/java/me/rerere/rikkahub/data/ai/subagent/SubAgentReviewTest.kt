package me.rerere.rikkahub.data.ai.subagent

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SubAgentReviewTest {

    private fun node(msg: UIMessage) = MessageNode(id = Uuid.random(), messages = listOf(msg), selectIndex = 0)

    private fun sampleTranscript(): List<SubAgentTranscriptEntry> {
        val nodes = listOf(
            node(UIMessage.user("排查支付超时问题")),
            node(
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    parts = listOf(
                        UIMessagePart.Reasoning(reasoning = "先看看 order-service 的重试配置"),
                        UIMessagePart.Tool(
                            toolCallId = "t1",
                            toolName = "workspace_grep",
                            input = """{"query":"PaymentTimeout","path":"order-service"}""",
                            output = listOf(UIMessagePart.Text("order-service/retry.kt:42: maxAttempts = 8")),
                        ),
                    ),
                )
            ),
            node(UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("找到原因：maxAttempts 配置成了 8，且没有指数退避。")))),
            node(UIMessage.user("summary").copy(isContextCheckpoint = true)),
            node(UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("最终结论：把 maxAttempts 改成 3 并加指数退避")))),
        )
        return buildSubAgentTranscript(nodes)
    }

    @Test
    fun `transcript indexes tool names inputs outputs and skips checkpoints`() {
        val entries = sampleTranscript()
        assertEquals(4, entries.size)
        assertEquals(listOf(0, 1, 2, 3), entries.map { it.position })

        val toolEntry = entries[1]
        assertTrue(toolEntry.toolNames.contains("workspace_grep"))
        assertTrue(toolEntry.text.contains("PaymentTimeout"))
        assertTrue(toolEntry.text.contains("maxAttempts = 8"))
        assertFalse(entries.any { it.text == "summary" })
    }

    @Test
    fun `local search matches tool outputs and respects AND semantics and role filter`() {
        val entries = sampleTranscript()
        val hits = searchTranscriptLocally(entries, "maxattempts 退避")
        assertTrue(hits.isNotEmpty())
        assertEquals("ASSISTANT", hits.first().first.role)

        val filtered = searchTranscriptLocally(entries, "maxAttempts", role = "ASSISTANT")
        assertEquals(3, filtered.size)
        assertTrue(filtered.all { it.first.role == "ASSISTANT" })
        assertTrue(searchTranscriptLocally(entries, "maxAttempts", role = "USER").isEmpty())

        assertTrue(searchTranscriptLocally(entries, "maxAttempts 不存在的关键词zzz").isEmpty())
    }

    @Test
    fun `mergeSearchHits keeps FTS order first and deduplicates local matches`() {
        val entries = sampleTranscript()
        val merged = mergeSearchHits(
            entries = entries,
            ftsHits = listOf(entries[2].messageId to "snippet-from-fts"),
            query = "maxAttempts",
            limit = 10,
        )
        assertEquals(entries[2].position, merged.first().entry.position)
        assertEquals("snippet-from-fts", merged.first().snippet)
        assertEquals(merged.map { it.entry.position }.distinct().size, merged.size)
    }

    @Test
    fun `snippet highlights terms in brackets and stays bounded`() {
        val long = "前缀".repeat(200) + " 目标关键词在这里 " + "后缀".repeat(200)
        val snippet = buildSnippet(long, listOf("目标关键词"), maxChars = 200)
        assertTrue(snippet.contains("[目标关键词]"))
        assertTrue(snippet.length < 320)
        assertTrue(snippet.startsWith("...") && snippet.endsWith("..."))
    }

    @Test
    fun `snippet keeps original offsets and casing when matching mixed case terms`() {
        val text = "İ: maxAttempts and MAXATTEMPTS"
        assertEquals(
            "İ: [maxAttempts] and [MAXATTEMPTS]",
            buildSnippet(text, listOf("MaxAttempts")),
        )
    }

    @Test
    fun `position review deduplicates overlapping windows and reports missing`() {
        val entries = sampleTranscript()
        val (items, missing) = buildPositionReview(entries, positions = listOf(0, 1, 99), contextRadius = 1)
        assertEquals(listOf(99), missing)
        val positions = items.map { (it["position"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() }
        assertEquals(listOf(0, 1, 2), positions)
    }

    @Test
    fun `review json carries brackets snippet and context neighbours`() {
        val entries = sampleTranscript()
        val byPos = entries.associateBy { it.position }
        val json = SearchHit(entries[2], buildSnippet(entries[2].text, listOf("maxAttempts"))).toReviewJson(byPos, contextRadius = 1)
        assertTrue(json["snippet"].toString().contains("[maxAttempts]"))
        assertTrue(json.containsKey("context_before"))
        assertTrue(json.containsKey("context_after"))
    }
}

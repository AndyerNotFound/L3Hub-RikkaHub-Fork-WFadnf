package me.rerere.rikkahub.data.ai.subagent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.rikkahub.data.ai.tools.local.buildReturnContentTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SubAgentResultsTest {
    @Test
    fun `only last successful return_content reaches the waiter and late notice`() = runTest {
        var content: String? = null
        val tool = buildReturnContentTool { content = it }
        assertEquals(RETURN_CONTENT_TOOL_NAME, tool.name)
        assertFalse(tool.isReadOnly)
        val exact = "  {\"error\":\"data\"}\n\n"
        tool.execute(buildJsonObject { put("content", "obsolete") })
        assertFalse(hasToolError(tool.execute(buildJsonObject { put("content", exact) })))
        assertTrue(hasToolError(tool.execute(buildJsonObject { put("content", 123) })))
        assertTrue(hasToolError(tool.execute(buildJsonObject { })))
        val result = subAgentTurnResult(UIMessage.assistant("not for parent"), null, false, content)
        assertEquals(exact, result.text)
        assertFalse(hasToolError(listOf(result)))
        val caller = Uuid.random()
        val sync = SubAgentHandoff(caller, true)
        sync.finish(result)
        assertEquals(exact, sync.runCall { sync.awaitReply(1) }.text)
        val late = SubAgentHandoff(caller, true)
        late.runCall { late.awaitReply(1) }
        late.finish(result)
        val turn = TurnCompletion(result.text, caller, listOf(late))
        assertEquals(setOf(caller), turn.pendingRecipients())
        assertEquals(exact, turn.result)
    }

    @Test
    fun `explicit empty content is not absence and cannot mask a failure or approval`() {
        val body = UIMessage.assistant("private")
        assertEquals("", subAgentTurnResult(body, null, false, "").text)
        assertEquals("  ", subAgentTurnResult(null, null, false, "  ").text)
        assertEquals("private", subAgentTurnResult(body, null, false).text)
        assertEquals("failed", subAgentTurnResult(body, IllegalStateException("failed"), false, "set").text)
        assertTrue(hasToolError(listOf(subAgentTurnResult(body, null, true, "set"))))
    }

    @Test
    fun `timeout before completion forwards the late answer once per caller`() = runTest {
        val caller = Uuid.random()
        val wait = SubAgentHandoff(caller, wait = true)
        val bypass = SubAgentHandoff(caller, wait = false)
        val error = wait.runCall { wait.awaitReply(1) }
        assertEquals("Timed out waiting for sub-agent after 1s.", error.text)
        assertTrue(hasToolError(listOf(error)))
        wait.finish(UIMessagePart.Text("late"))
        val turn = TurnCompletion("late", caller, listOf(wait, bypass))
        assertEquals(setOf(caller), turn.pendingRecipients())
    }

    @Test
    fun `completion followed by cancellation before return falls back to inbox`() = runTest {
        val caller = Uuid.random()
        val wait = SubAgentHandoff(caller, wait = true)
        val received = CompletableDeferred<Unit>()
        val reader = launch {
            wait.runCall {
                assertEquals("done", wait.awaitReply(1).text)
                received.complete(Unit)
                awaitCancellation()
            }
        }
        wait.finish(UIMessagePart.Text("done"))
        received.await()
        val turn = TurnCompletion("done", caller, listOf(wait))
        val recipients = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { turn.pendingRecipients() }
        assertFalse(recipients.isCompleted)
        reader.cancelAndJoin()
        assertEquals(setOf(caller), recipients.await())
    }

    @Test
    fun `one accepted interjection suppresses only its own callers duplicate`() = runTest {
        val parent = Uuid.random()
        val ancestor = Uuid.random()
        val wait = SubAgentHandoff(parent, wait = true)
        wait.finish(UIMessagePart.Text("done"))
        val calls = listOf(wait, SubAgentHandoff(parent, false), SubAgentHandoff(ancestor, false))
        val turn = TurnCompletion("done", parent, calls)
        assertEquals("done", wait.runCall { wait.awaitReply(1) }.text)
        assertEquals(setOf(ancestor), turn.pendingRecipients())
        assertEquals(setOf(parent), TurnCompletion("next", parent, emptyList()).pendingRecipients())
    }

    @Test
    fun `stopped without answer is not a timeout`() = runTest {
        val wait = SubAgentHandoff(Uuid.random(), wait = true)
        wait.stop()
        val error = wait.runCall { wait.awaitReply(1) }
        assertEquals("Sub-agent was stopped or interrupted.", error.text)
        assertTrue(hasToolError(listOf(error)))
    }

    @Test
    fun `only final reply text reaches both the waiter and the inbox`() = runTest {
        val message = UIMessage.assistant("准备调用工具").copy(
            parts = listOf(
                UIMessagePart.Text("准备调用工具"),
                UIMessagePart.Tool("id", "read", "{}", output = listOf(UIMessagePart.Text("工具输出"))),
                UIMessagePart.Text("过程说明"),
                UIMessagePart.Notice("通知", "其他任务"),
                UIMessagePart.Reasoning("推理"),
                UIMessagePart.Text("    第一段\n\n第二段"),
                UIMessagePart.Text("末尾\n"),
            )
        )
        val result = subAgentTurnResult(message, failure = null, awaitingApproval = false)
        val caller = Uuid.random()
        val wait = SubAgentHandoff(caller, wait = true)
        wait.finish(result)
        val turn = TurnCompletion(result.text, caller, listOf(wait))
        assertEquals("    第一段\n\n第二段\n末尾\n", turn.result)
        assertEquals(turn.result, wait.runCall { wait.awaitReply(1) }.text)
        assertFalse(hasToolError(listOf(result)))
        assertTrue(turn.pendingRecipients().isEmpty())
    }

    @Test
    fun `JSON answer is neither re-encoded nor mistaken for a tool error`() {
        val body = """{"error":"example","ok":false}"""
        val result = subAgentTurnResult(UIMessage.assistant(body), failure = null, awaitingApproval = false)
        assertEquals(body, result.text)
        assertFalse(hasToolError(listOf(result)))
    }

    @Test
    fun `failed turn returns only the error and acknowledges it once`() = runTest {
        val caller = Uuid.random()
        val wait = SubAgentHandoff(caller, wait = true)
        val error = "请求失败\n服务不可用"
        val result = subAgentTurnResult(UIMessage.assistant("未完成"), IllegalStateException(error), false)
        wait.finish(result)
        assertEquals(error, wait.runCall { wait.awaitReply(1) }.text)
        assertTrue(hasToolError(listOf(result)))
        assertTrue(TurnCompletion(result.text, caller, listOf(wait)).pendingRecipients().isEmpty())
    }

    @Test
    fun `approval and missing text never return partial replies or user messages`() {
        val pending = subAgentTurnResult(UIMessage.assistant("未完成"), failure = null, awaitingApproval = true)
        assertEquals("Sub-agent is waiting for tool approval.", pending.text)
        assertTrue(hasToolError(listOf(pending)))
        val toolOnly = UIMessage.assistant("进度").let { it.copy(parts = it.parts + UIMessagePart.Tool("id", "read", "{}")) }
        for (message in listOf(null, UIMessage.user("新任务"), UIMessage.assistant("   "), toolOnly)) {
            val result = subAgentTurnResult(message, failure = null, awaitingApproval = false)
            assertEquals("Sub-agent returned no text.", result.text)
            assertTrue(hasToolError(listOf(result)))
        }
    }
}

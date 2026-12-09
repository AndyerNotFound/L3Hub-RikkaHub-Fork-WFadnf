package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonNull
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.projectToolResultForModel
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class HostToolExecutionTest {
    @Test
    fun `host tool reply uses the same provider result projection`() {
        val args = "{\"path\":\"a\"}"
        val output = listOf(UIMessagePart.Text("full result"))

        assertEquals(
            listOf(UIMessagePart.Text(args)),
            projectToolResultForModel(args, output, ToolResultType.WRITE, includeDetails = false),
        )
    }

    @Test
    fun `a write waits for an explicit decision and denial never executes it`() = runTest {
        var executed = false
        val decision = CompletableDeferred<ToolApprovalState>()
        val tool = Tool("write", "", needsApproval = { true }, execute = { executed = true; emptyList() })
        val running = async { executeHostTool(JsonNull, { tool }, { decision.await() }) }
        yield()
        assertFalse(running.isCompleted)
        assertFalse(executed)
        decision.complete(ToolApprovalState.Denied("no"))
        assertTrue(running.await().decision is ToolApprovalState.Denied)
        assertFalse(executed)
    }

    @Test
    fun `revocation during approval prevents execution`() = runTest {
        var enabled = true
        var executed = false
        val tool = Tool("write", "", needsApproval = { true }, execute = { executed = true; emptyList() })
        val failure = runCatching {
            executeHostTool(JsonNull, { check(enabled); tool }, { enabled = false; ToolApprovalState.Approved })
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertFalse(executed)
    }

    @Test
    fun `approval exceptions fail closed and only this invocation is approved`() = runTest {
        var approvals = 0
        var executions = 0
        val tool = Tool("write", "", needsApproval = { error("unavailable") }, execute = { executions++; listOf(UIMessagePart.Text("done")) })
        repeat(2) { executeHostTool(JsonNull, { tool }, { approvals++; ToolApprovalState.Approved }) }
        assertEquals(2, approvals)
        assertEquals(2, executions)
    }

    @Test
    fun `approval is scoped to conversation even when model call ids collide`() = runTest {
        val first = Uuid.random()
        val second = Uuid.random()
        val adapter = HostApprovalAdapter(publish = { _, _ -> })
        val part = UIMessagePart.Tool("same-call", "write", "{}")
        val one = async { adapter.request(first, part) }
        val two = async { adapter.request(second, part) }
        yield()
        assertFalse(adapter.complete(Uuid.random(), "same-call", true, "", null))
        assertTrue(adapter.complete(first, "same-call", true, "", null))
        assertEquals(ToolApprovalState.Approved, one.await())
        assertFalse(two.isCompleted)
        adapter.cancel(second)
        assertTrue(two.await() is ToolApprovalState.Denied)
    }

    @Test
    fun `expired approvals deny and cannot be completed later`() = runTest {
        val id = Uuid.random()
        val published = mutableListOf<ToolApprovalState>()
        val adapter = HostApprovalAdapter(publish = { _, tool -> published += tool.approvalState }, timeoutMillis = 1)
        val outcome = adapter.request(id, UIMessagePart.Tool("expired", "write", "{}"))
        assertTrue(outcome is ToolApprovalState.Denied)
        assertEquals(listOf(ToolApprovalState.Pending, outcome), published)
        assertFalse(adapter.complete(id, "expired", true, "", null))
    }

    @Test
    fun `canceled approvals publish a final denial`() = runTest {
        val published = mutableListOf<ToolApprovalState>()
        val adapter = HostApprovalAdapter(publish = { _, tool -> published += tool.approvalState })
        val request = async { adapter.request(Uuid.random(), UIMessagePart.Tool("c", "write", "{}")) }
        yield()
        request.cancel()
        request.join()
        assertEquals(ToolApprovalState.Pending, published.first())
        assertTrue(published.last() is ToolApprovalState.Denied)
    }

    @Test
    fun `a selector call executes the callback that keeps the full result`() = runTest {
        var previewCalls = 0
        var fullCalls = 0
        val tool = Tool(
            name = "read",
            description = "",
            resultType = ToolResultType.READ,
            execute = {
                previewCalls++
                listOf(UIMessagePart.Text("preview"))
            },
            executeWithResultSelector = {
                fullCalls++
                listOf(UIMessagePart.Text("entire body"))
            },
        )

        val plain = executeHostTool(JsonNull, { tool }, { ToolApprovalState.Approved })
        assertEquals(listOf(UIMessagePart.Text("preview")), plain.output)
        assertEquals(1, previewCalls)

        // 截断发生在执行层：带选择器时要走保留原始输出的那条路径，否则选择器只能选到预览
        val narrowed = executeHostTool(JsonNull, { tool }, { ToolApprovalState.Approved }, keepFullResult = true)
        assertEquals(listOf(UIMessagePart.Text("entire body")), narrowed.output)
        assertEquals(1, previewCalls)
        assertEquals(1, fullCalls)
    }
}

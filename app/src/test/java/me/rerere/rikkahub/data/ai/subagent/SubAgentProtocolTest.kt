package me.rerere.rikkahub.data.ai.subagent

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.ToolInboxMode
import me.rerere.ai.core.ToolResultType
import me.rerere.rikkahub.data.ai.tools.local.buildSubAgentTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubAgentProtocolTest {
    @Test
    fun `only nonwaiting send and patch bypass the caller inbox`() {
        val tools = buildSubAgentTools(kotlin.uuid.Uuid.random()) { null }.associateBy { it.name }
        val defaults = buildJsonObject { }
        val wait = buildJsonObject { put("wait", true) }
        for (name in listOf(SEND_SUBAGENT_TOOL_NAME, PATCH_SUBAGENT_TOOL_NAME)) {
            val tool = tools.getValue(name)
            assertEquals(ToolInboxMode.BYPASS, tool.inboxModeForArguments(defaults))
            assertFalse(tool.waitsForExternalResultForArguments(defaults))
            assertEquals(ToolInboxMode.BLOCKING, tool.inboxModeForArguments(wait))
            assertTrue(tool.waitsForExternalResultForArguments(wait))
            assertEquals(ToolResultType.READ, tool.resultTypeForArguments(wait))
        }
        for (name in listOf(STOP_SUBAGENT_TOOL_NAME, REVIEW_SUBAGENT_TOOL_NAME)) {
            assertEquals(ToolInboxMode.BLOCKING, tools.getValue(name).inboxModeForArguments(defaults))
        }
    }


    @Test
    fun `send request defaults to interject when mode omitted`() {
        val req = parseSendSubAgentRequest(buildJsonObject { put("message", "  去查一下日志  ") })
        assertEquals("去查一下日志", req.message)
        assertEquals(SubAgentDeliveryMode.INTERJECT, req.mode)
        assertNull(req.conversationId)
        assertFalse(req.wait)
        assertEquals(DEFAULT_SUB_AGENT_TIMEOUT_SECONDS, req.timeoutSeconds)
    }

    @Test
    fun `send request parses all three delivery modes and aliases`() {
        fun modeOf(raw: String) = parseSendSubAgentRequest(
            buildJsonObject {
                put("message", "hi")
                put("mode", raw)
            }
        ).mode

        assertEquals(SubAgentDeliveryMode.INTERRUPT, modeOf("interrupt"))
        assertEquals(SubAgentDeliveryMode.INTERRUPT, modeOf("  INTERRUPT "))
        assertEquals(SubAgentDeliveryMode.INTERJECT, modeOf("interject"))
        assertEquals(SubAgentDeliveryMode.QUEUE, modeOf("queue"))
        assertEquals(SubAgentDeliveryMode.QUEUE, modeOf("queued"))
    }

    @Test
    fun `unknown mode is rejected instead of silently dropping or interrupting`() {
        val err = runCatching {
            parseSendSubAgentRequest(buildJsonObject {
                put("message", "x")
                put("mode", "yolo")
            })
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message!!.contains("mode"))
    }

    @Test
    fun `blank message and missing conversation_id for stop or patch are rejected`() {
        assertTrue(runCatching { parseSendSubAgentRequest(buildJsonObject { put("message", "   ") }) }.isFailure)
        assertTrue(runCatching { parseSendSubAgentRequest(buildJsonObject { }) }.isFailure)
        assertTrue(runCatching { parseStopSubAgentRequest(buildJsonObject { }) }.isFailure)
        assertTrue(runCatching { parsePatchSubAgentRequest(buildJsonObject { }) }.isFailure)
    }

    @Test
    fun `timeout is clamped into safe range`() {
        val low = parseSendSubAgentRequest(buildJsonObject {
            put("message", "x")
            put("timeout_seconds", 0)
        })
        assertEquals(1L, low.timeoutSeconds)

        val high = parseSendSubAgentRequest(buildJsonObject {
            put("message", "x")
            put("timeout_seconds", 999_999)
        })
        assertEquals(MAX_SUB_AGENT_TIMEOUT_SECONDS, high.timeoutSeconds)
    }

    @Test
    fun `stop and patch defaults prevent runaway side effects`() {
        val stop = parseStopSubAgentRequest(buildJsonObject { put("conversation_id", "c1") })
        assertTrue(stop.killBackground)
        assertTrue(stop.clearQueue)

        val patch = parsePatchSubAgentRequest(buildJsonObject { put("conversation_id", "c1") })
        assertFalse("patch must not silently approve tool side effects by default", patch.approvePending)
        assertFalse(patch.retryLast)
        assertFalse(patch.wait)
        assertNull(patch.instruction)

        val patchApprove = parsePatchSubAgentRequest(buildJsonObject {
            put("conversation_id", "c1")
            put("approve_pending", true)
            put("instruction", "  继续修第三个用例  ")
        })
        assertTrue(patchApprove.approvePending)
        assertEquals("继续修第三个用例", patchApprove.instruction)
    }

    @Test
    fun `review request validates positions and clamps limits`() {
        val req = parseReviewSubAgentRequest(buildJsonObject {
            put("conversation_id", "abc")
            put("query", "   ")
            put("positions", buildJsonArray {
                add(kotlinx.serialization.json.JsonPrimitive(3))
                add(kotlinx.serialization.json.JsonPrimitive(1))
                add(kotlinx.serialization.json.JsonPrimitive(3))
            })
            put("context", 99)
            put("limit", 0)
            put("role", "assistant")
        })
        assertNull("blank query should be treated as absent", req.query)
        assertEquals(listOf(3, 1), req.positions)
        assertEquals(10, req.context)
        assertEquals(1, req.limit)
        assertEquals("ASSISTANT", req.role)

        assertTrue(
            runCatching {
                parseReviewSubAgentRequest(buildJsonObject {
                    put("positions", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(-1)) })
                })
            }.isFailure
        )
    }

    @Test
    fun `persisted running without live job is reported as interrupted`() {
        assertEquals(
            SUB_AGENT_STATE_INTERRUPTED,
            effectiveSubAgentStatus(
                storedState = SUB_AGENT_STATE_RUNNING,
                hasActiveJob = false,
                isAwaitingApproval = false,
                hasQueuedMessages = false,
                inboxPaused = false,
                hasMessages = true,
            )
        )
        assertEquals(
            SUB_AGENT_STATE_RUNNING,
            effectiveSubAgentStatus(
                storedState = SUB_AGENT_STATE_RUNNING,
                hasActiveJob = true,
                isAwaitingApproval = false,
                hasQueuedMessages = false,
                inboxPaused = false,
                hasMessages = true,
            )
        )
        assertEquals(
            SUB_AGENT_STATE_STOPPED,
            effectiveSubAgentStatus(
                storedState = SUB_AGENT_STATE_STOPPED,
                hasActiveJob = false,
                isAwaitingApproval = false,
                hasQueuedMessages = true,
                inboxPaused = true,
                hasMessages = true,
            )
        )
    }

    @Test
    fun `normal turn completion is completed not interrupted`() {
        assertEquals(
            SUB_AGENT_STATE_COMPLETED,
            settledSubAgentStatusAfterTurn(
                cause = null,
                explicitlyStopped = false,
                isAwaitingApproval = false,
                hasQueuedMessages = false,
                inboxPaused = false,
            )
        )
        assertEquals(
            SUB_AGENT_STATE_QUEUED,
            settledSubAgentStatusAfterTurn(
                cause = null,
                explicitlyStopped = false,
                isAwaitingApproval = false,
                hasQueuedMessages = true,
                inboxPaused = false,
            )
        )
        assertEquals(
            SUB_AGENT_STATE_AWAITING_APPROVAL,
            settledSubAgentStatusAfterTurn(
                cause = null,
                explicitlyStopped = false,
                isAwaitingApproval = true,
                hasQueuedMessages = false,
                inboxPaused = false,
            )
        )
        assertEquals(
            SUB_AGENT_STATE_FAILED,
            settledSubAgentStatusAfterTurn(
                cause = IllegalStateException("401"),
                explicitlyStopped = false,
                isAwaitingApproval = false,
                hasQueuedMessages = false,
                inboxPaused = true,
            )
        )
        assertEquals(
            SUB_AGENT_STATE_STOPPED,
            settledSubAgentStatusAfterTurn(
                cause = kotlinx.coroutines.CancellationException("stopped"),
                explicitlyStopped = true,
                isAwaitingApproval = false,
                hasQueuedMessages = false,
                inboxPaused = true,
            )
        )
    }

    @Test
    fun `tool names constant matches the four required names`() {
        assertEquals(
            listOf("send_subagent", "stop_subagent", "patch_subagent", "review_subagent"),
            SUB_AGENT_TOOL_NAMES,
        )
    }
}

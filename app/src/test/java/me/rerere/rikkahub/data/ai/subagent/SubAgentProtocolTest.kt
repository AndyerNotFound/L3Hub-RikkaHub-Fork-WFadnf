package me.rerere.rikkahub.data.ai.subagent

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.ToolInboxMode
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.ai.tools.local.buildSubAgentTools
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SubAgentProtocolTest {
    @Test
    fun `type and bypass are independent on send and only bypass is exposed on patch`() {
        val tools = buildSubAgentTools(Uuid.random()) { null }.associateBy { it.name }
        val send = tools.getValue(SEND_SUBAGENT_TOOL_NAME)
        val patch = tools.getValue(PATCH_SUBAGENT_TOOL_NAME)
        for (tool in listOf(send, patch)) {
            val props = (tool.parameters() as InputSchema.Obj).properties
            assertEquals(tool == send, "type" in props)
            assertTrue("bypass" in props)
            assertFalse("mode" in props || "wait" in props)
            assertEquals(ToolInboxMode.BYPASS, tool.inboxModeForArguments(buildJsonObject { }))
        }
        for (delivery in SubAgentDeliveryMode.entries) {
            for (bypass in listOf(true, false)) {
                val args = buildJsonObject {
                    put("message", "follow up")
                    put("conversation_id", "child")
                    put("type", delivery.wire)
                    put("bypass", bypass)
                }
                val request = parseSendSubAgentRequest(args)
                assertEquals(delivery, request.mode)
                assertEquals(!bypass, request.wait)
                assertEquals(if (bypass) ToolInboxMode.BYPASS else ToolInboxMode.BLOCKING, send.inboxModeForArguments(args))
                assertEquals(!bypass, send.waitsForExternalResultForArguments(args))
            }
        }
        for (name in listOf(STOP_SUBAGENT_TOOL_NAME, REVIEW_SUBAGENT_TOOL_NAME)) {
            assertEquals(ToolInboxMode.BLOCKING, tools.getValue(name).inboxModeForArguments(buildJsonObject { }))
        }
    }

    @Test
    fun `legacy wait and mode work but explicit bypass and type win even when false`() {
        val tools = buildSubAgentTools(Uuid.random()) { null }.associateBy { it.name }
        for (flag in listOf(true, false)) {
            for (modern in listOf(false, true)) {
                val args = buildJsonObject {
                    put("conversation_id", "child")
                    put("message", "task")
                    put("mode", "queue")
                    put("wait", flag)
                    if (modern) {
                        put("type", "interrupt")
                        put("bypass", flag)
                    }
                }
                val waiting = if (modern) !flag else flag
                val send = parseSendSubAgentRequest(args)
                assertEquals(if (modern) SubAgentDeliveryMode.INTERRUPT else SubAgentDeliveryMode.QUEUE, send.mode)
                assertEquals(waiting, send.wait)
                assertEquals(waiting, parsePatchSubAgentRequest(args).wait)
                for (name in listOf(SEND_SUBAGENT_TOOL_NAME, PATCH_SUBAGENT_TOOL_NAME)) {
                    val tool = tools.getValue(name)
                    assertEquals(waiting, tool.waitsForExternalResultForArguments(args))
                    assertEquals(if (waiting) ToolInboxMode.BLOCKING else ToolInboxMode.BYPASS, tool.inboxModeForArguments(args))
                    val read = name == SEND_SUBAGENT_TOOL_NAME || waiting
                    assertEquals(if (read) ToolResultType.READ else ToolResultType.WRITE, tool.resultTypeForArguments(args))
                }
            }
        }
    }

    @Test
    fun `model is advertised with the allowed names and IDs for creation and follow ups`() {
        val a = Model(modelId = "chat-a", displayName = "A")
        val b = Model(modelId = "chat-b", displayName = "B")
        val settings = Settings(
            providers = listOf(ProviderSetting.OpenAI(models = listOf(a, b))),
            subAgentModelIds = listOf(b.id),
        )
        val tools = buildSubAgentTools(Uuid.random(), settings.subAgentModels()) { null }
        assertFalse(tools.any { it.name == RETURN_CONTENT_TOOL_NAME })
        val send = tools.single { it.name == SEND_SUBAGENT_TOOL_NAME }
        val schema = send.parameters() as InputSchema.Obj
        assertTrue("model" in schema.properties)
        assertFalse("model_id" in schema.properties)
        assertEquals(listOf("message"), schema.required)
        assertTrue(send.description.contains(b.id.toString()))
        assertFalse(send.description.contains(a.id.toString()))
        assertEquals(b.id, settings.resolveRequestedSubAgentModel("B").id)
        assertEquals(b.id, settings.resolveRequestedSubAgentModel("chat-b").id)
        assertTrue(runCatching { settings.resolveRequestedSubAgentModel(a.id.toString()) }.isFailure)
        fun request(key: String) = parseSendSubAgentRequest(buildJsonObject {
            put("message", "continue")
            put("conversation_id", "child")
            put(key, " chat-b ")
        })
        assertEquals("chat-b", request("model").modelId)
        assertEquals(request("model_id"), request("model"))
    }

    @Test
    fun `model choices exclude non chat and disabled providers and reject ambiguity`() {
        val first = Model(modelId = "same")
        val other = Model(modelId = "same")
        val settings = Settings(providers = listOf(
            ProviderSetting.OpenAI(models = listOf(first, other, Model(type = ModelType.IMAGE))),
            ProviderSetting.OpenAI(enabled = false, models = listOf(Model(modelId = "hidden"))),
        ))
        assertEquals(listOf(first, other), settings.subAgentModels())
        assertTrue(runCatching { settings.resolveRequestedSubAgentModel("same") }.isFailure)
        assertEquals(first, settings.resolveRequestedSubAgentModel(first.id.toString()))
        assertEquals(other, settings.copy(subAgentModelIds = listOf(other.id)).resolveRequestedSubAgentModel("same"))
    }

    @Test
    fun `implicit choice recovers from disabled defaults but an explicit model never silently changes`() {
        val disabled = Model(modelId = "offline")
        val fallback = Model(modelId = "available")
        val settings = Settings(
            chatModelId = disabled.id,
            providers = listOf(
                ProviderSetting.OpenAI(enabled = false, models = listOf(disabled)),
                ProviderSetting.OpenAI(models = listOf(fallback)),
            ),
        )
        val parent = Conversation.ofId(Uuid.random())
        val assistant = settings.getCurrentAssistant().copy(chatModelId = disabled.id)
        assertEquals(fallback, resolveSubAgentModel(settings, assistant, parent, null))
        assertTrue(runCatching { resolveSubAgentModel(settings, assistant, parent, "offline") }.isFailure)
        val blocked = settings.copy(subAgentModelIds = listOf(disabled.id))
        assertTrue(runCatching { resolveSubAgentModel(blocked, assistant, parent, null) }.isFailure)
    }

    @Test
    fun `switch keeps child settings and revalidates the selected model at dispatch`() {
        val a = Model(modelId = "a")
        val b = Model(modelId = "b", tools = setOf(BuiltInTools.Search))
        val settings = Settings(providers = listOf(ProviderSetting.OpenAI(models = listOf(a, b))))
        val config = ConversationConfig(chatModelId = a.id, enableWebSearch = true, workspaceId = Uuid.random())
        val root = Conversation.ofId(Uuid.random()).copy(config = config)
        val child = root.copy(id = Uuid.random(), parentConversationId = root.id)
        val switched = child.withSubAgentModel(settings, b.id)
        assertEquals(child.copy(config = config.copy(chatModelId = b.id, builtInSearch = true)), switched)
        assertEquals(child, switched.withSubAgentModel(settings, a.id))
        assertTrue(runCatching { root.withSubAgentModel(settings, b.id) }.isFailure)
        val restricted = settings.copy(subAgentModelIds = listOf(a.id))
        assertTrue(runCatching { child.withSubAgentModel(restricted, b.id) }.isFailure)
    }

    @Test
    fun `only a running cross model interjection changes delivery mode`() {
        val a = Uuid.random()
        val b = Uuid.random()
        val interject = SubAgentDeliveryMode.INTERJECT
        assertEquals(SubAgentDeliveryMode.QUEUE, interject.forRunningModel(true, a, b))
        assertEquals(interject, interject.forRunningModel(true, a, null))
        assertEquals(interject, interject.forRunningModel(true, a, a))
        assertEquals(interject, interject.forRunningModel(false, a, b))
        for (mode in listOf(SubAgentDeliveryMode.INTERRUPT, SubAgentDeliveryMode.QUEUE)) {
            assertEquals(mode, mode.forRunningModel(true, a, b))
        }
    }

    @Test
    fun `send request defaults to interject when type omitted`() {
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
    fun `unknown type is rejected instead of silently dropping or interrupting`() {
        val err = runCatching {
            parseSendSubAgentRequest(buildJsonObject {
                put("message", "x")
                put("type", "yolo")
                put("mode", "interrupt")
            })
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message!!.contains("type"))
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

package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.tools.local.SUB_AGENT_AWAIT_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.SUB_AGENT_LIST_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.SUB_AGENT_TOOL_NAME
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** Every host tool call rechecks identity, live permissions and argument-based approval. */
internal class HostToolAdapter(
    private val settings: SettingsStore,
    private val conversations: ConversationRepository,
    private val requests: ChatRequestFactory,
    private val approvals: HostApprovalAdapter,
    private val chat: () -> ChatService,
) {
    private val writes = Mutex()
    private val active = ConcurrentHashMap<Uuid, MutableSet<Job>>()
    private val stopped = ConcurrentHashMap.newKeySet<Uuid>()

    fun cancel(id: Uuid) {
        stopped.add(id)
        approvals.cancel(id)
        active[id]?.toList()?.forEach { it.cancel() }
    }

    fun resume(id: Uuid) {
        if (id in stopped) {
            check(active[id].orEmpty().none { it.isActive }) { "Sub-agent tools are still stopping" }
            stopped.remove(id)
        }
    }

    suspend fun answer(frame: JsonObject): JsonObject {
        val id = frame.getValue("id").jsonPrimitive.content
        return try {
            val childId = Uuid.parse(frame.getValue("model").jsonPrimitive.content)
            check(childId !in stopped) { "Sub-agent was stopped" }
            val job = currentCoroutineContext()[Job] ?: error("Host request has no job")
            val jobs = active.computeIfAbsent(childId) { ConcurrentHashMap.newKeySet() }
            jobs.add(job)
            try {
                val name = frame.getValue("name").jsonPrimitive.content
                val args = frame.getValue("arguments")
                require(args.toString().toByteArray().size <= BRIDGE_BODY_BYTES)
                suspend fun resolve(): me.rerere.ai.core.Tool {
                    check(childId !in stopped) { "Sub-agent was stopped" }
                    val child = conversations.getConversationById(childId) ?: error("Sub-agent was deleted")
                    val delegation = child.config?.bridgeDelegation ?: error("No delegated capability snapshot")
                    check(frame.getValue("agent_uid").jsonPrimitive.content == delegation.uid) { "Sub-agent identity mismatch" }
                    check(name in delegation.allowedTools) { "Tool is outside the delegated capability snapshot" }
                    return requests.createContext(settings.awaitLoaded(), child).tools.firstOrNull { it.name == name }
                        ?: error("Tool was disabled since dispatch")
                }
                val callId = frame.getValue("call_id").jsonPrimitive.content
                val part = UIMessagePart.Tool(callId, name, args.toString())
                val timeout = frame.getValue("timeout_millis").jsonPrimitive.content.toLong().coerceIn(1, 1_800_000)
                val outcome = withTimeoutOrNull(timeout) {
                    suspend fun execute() = executeHostTool(args, ::resolve) { approvals.request(childId, part) }
                    // Delegation can wait on another host request, so it must not hold the write lock.
                    if (name in setOf(SUB_AGENT_TOOL_NAME, SUB_AGENT_AWAIT_TOOL_NAME, SUB_AGENT_LIST_TOOL_NAME)) execute()
                    else writes.withLock { execute() }
                } ?: HostToolOutcome(ToolApprovalState.Denied("Host tool timed out"), listOf(UIMessagePart.Text("Host tool timed out")))
                chat().updateBridgeConversation(childId) { conversation ->
                    conversation.updateCurrentMessages(conversation.currentMessages.map { message ->
                        message.copy(parts = message.parts.map {
                            if (it is UIMessagePart.Tool && it.toolCallId == callId) {
                                it.copy(output = outcome.output, approvalState = outcome.decision)
                            } else it
                        })
                    })
                }
                buildJsonObject {
                    put("type", "tool_reply"); put("id", id)
                    put("content", outcome.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text })
                    put("error", outcome.decision is ToolApprovalState.Denied)
                }
            } finally {
                jobs.remove(job)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            buildJsonObject {
                put("type", "tool_reply"); put("id", id)
                put("content", "Host tool refused or failed (${e::class.simpleName})"); put("error", true)
            }
        }
    }
}

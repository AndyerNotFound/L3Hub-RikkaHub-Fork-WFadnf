package me.rerere.rikkahub.data.ai.bridge

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.modelParameters
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.ChatTurnContext
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.subagent.*
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.*
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatGenerationForegroundService
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.service.SessionActivity
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** Android owns authorization and persistence; LLL owns child loops and their hierarchy. */
class BridgeSubAgentRunner(
    private val context: Context,
    private val appScope: AppScope,
    private val settings: SettingsStore,
    private val conversations: ConversationRepository,
    private val requests: () -> ChatRequestFactory,
    private val providers: ProviderManager,
    private val usage: UsageRecorder,
    private val chat: () -> ChatService,
) : Closeable {
    private val sessions = ConcurrentHashMap<Uuid, BridgeSession>()
    private val gates = ConcurrentHashMap<Uuid, CompletableDeferred<Unit>>()
    private val controls = ConcurrentHashMap<Uuid, Mutex>()
    private val admission = Mutex()
    private val recovery = Mutex()
    @Volatile private var recovered = false
    private val approvals = HostApprovalAdapter(publish = { id, tool ->
        chat().updateBridgeConversation(id) { conversation ->
            conversation.updateCurrentMessages(BridgeMessages.updateLastTool(conversation.currentMessages, tool) {
                it.copy(approvalState = tool.approvalState)
            })
        }
    })
    private val archives = BridgeArchives(context, conversations, chat)
    private val foreground = ConcurrentHashMap<Uuid, Uuid>()
    private val tools by lazy { HostToolAdapter(settings, conversations, requests(), approvals, chat) }
    private val models by lazy { HostModelAdapter(settings, conversations, requests(), providers, usage, chat) }
    private val roots = ConcurrentHashMap<Uuid, BridgeRootSession>()

    suspend fun dispatch(
        parentConversationId: Uuid,
        target: String,
        task: String,
        wait: Boolean = false,
        timeoutSeconds: Int = DEFAULT_SUB_AGENT_WAIT_SECONDS,
        allowedTools: Set<String>? = null,
    ): String {
        require(task.isNotBlank() && task.toByteArray().size <= BRIDGE_BODY_BYTES) { "Task must contain 1..8 MiB of text" }
        recover()
        val childId = admission.withLock {
            val config = settings.awaitLoaded()
            val parent = chat().getConversation(parentConversationId) ?: error("Parent conversation was deleted")
            val parentTurn = requests().createContext(config, parent)
            check(LocalToolOption.SubAgent in parentTurn.assistant.localTools) { "Sub-agent dispatch is disabled" }
            val targetAssistant = dispatchableSubAgents(parentTurn.assistant, config.assistants)
                .filter { it.matchesSubAgentName(target) }.singleOrNull()
                ?: error("Sub-agent target is missing, ambiguous or unauthorized")
            val parentDelegation = parent.config?.bridgeDelegation
            val rootId = parentDelegation?.rootId ?: parent.id
            check(parentDelegation == null || sessions.containsKey(rootId)) { "The parent bridge process ended; start a new task" }
            val bridge = sessions[rootId] ?: createSession(rootId, parentTurn)
            val childId = Uuid.random()
            val inherited = parentTurn.tools.mapTo(mutableSetOf()) { it.name }.intersect(bridge.toolNames)
                .let { names -> parentDelegation?.allowedTools?.intersect(names) ?: names }
            require(allowedTools == null || inherited.containsAll(allowedTools)) { "allowed_tools must narrow the parent tools" }
            val limited = delegatedCapabilities(parentTurn.assistant, targetAssistant)
            val draft = Conversation(
                id = childId, assistantId = targetAssistant.id,
                title = task.trim().lineSequence().first().take(40), messageNodes = emptyList(),
                parentConversationId = parent.id, subAgentTask = task, subAgentState = SUB_AGENT_STATE_RUNNING,
            ).bindConfig(config)
            val childTurn = requests().createContext(config, draft, limited)
            val allowed = childTurn.tools.mapTo(mutableSetOf()) { it.name }.intersect(allowedTools ?: inherited)
            val capability = BridgeDelegation(
                rootId, "", parentDelegation?.uid ?: rootId.toString(), allowed, limited,
                allowBuiltInSearch = BuiltInTools.Search in parentTurn.model.tools && BuiltInTools.Search in childTurn.model.tools,
            )
            val child = draft.copy(config = draft.config!!.copy(bridgeDelegation = capability))
                .updateCurrentMessages(targetAssistant.presetMessages.map { it.copy(id = Uuid.random()) } + UIMessage.user(task))
            val presets = targetAssistant.presetMessages.map(BridgeMessages::plain)
            val system = requests().createPreview(config, child).systemPrompt
            require(system.toByteArray().size <= BRIDGE_BODY_BYTES) { "Sub-agent system prompt exceeds 8 MiB" }
            val gate = CompletableDeferred<Unit>()
            gates[childId] = gate
            if (wait) archives.claim(childId, parent.id)
            conversations.insertConversation(child)
            try {
                // Persist admission before sending a command: a killed host cannot leave a running ghost.
                archives.save(rootId, childId, BridgeAgentEvent(BridgeAgentSnapshot(
                    childId.toString(), rootId.toString(), capability.parentUid, subAgentLabel(targetAssistant),
                    task, childId.toString(), allowed.sorted(), "In pending",
                )))
                val snapshot = withContext(NonCancellable) {
                    bridge.command("dispatch", buildJsonObject {
                        put("parent_uid", capability.parentUid)
                        put("request", buildJsonObject {
                            put("task", task); put("name", subAgentLabel(targetAssistant)); put("background", true)
                            put("allowed_tools", JsonArray(allowed.sorted().map(::JsonPrimitive)))
                        })
                        put("preset", buildJsonObject {
                            put("model", childId.toString()); put("system_prompt", system)
                            put("messages", BridgeJson.encodeToJsonElement(ListSerializer(BridgeMessage.serializer()), presets))
                        })
                    }).single().also { agent ->
                        check(agent.model == childId.toString() && agent.parentUid == capability.parentUid)
                        chat().updateBridgeConversation(childId) {
                            it.copy(config = it.config!!.copy(bridgeDelegation = capability.copy(uid = agent.uid)))
                        }
                        gate.complete(Unit)
                        onEvent(rootId, BridgeAgentEvent(agent))
                    }
                }
                check(snapshot.uid.isNotBlank())
            } catch (e: Throwable) {
                gate.completeExceptionally(e)
                archives.release(childId)
                // Admission may have succeeded before a lost reply. Stop that whole process before failing it.
                withContext(NonCancellable) { failSession(rootId) }
                throw e
            } finally {
                gates.remove(childId, gate)
            }
            childId
        }
        return if (wait) awaitResult(parentConversationId, childId, timeoutSeconds) else
            "Sub-agent started. Conversation ID: $childId. Results arrive automatically."
    }

    private suspend fun createSession(rootId: Uuid, turn: ChatTurnContext): BridgeSession {
        val scope = CoroutineScope(SupervisorJob(appScope.coroutineContext[Job]) + Dispatchers.IO)
        val bridge = BridgeSession(BridgeProcess.start(context), scope,
            onRequest = { frame ->
                val childId = frame["model"]?.jsonPrimitive?.contentOrNull?.let { Uuid.parse(it) }
                childId?.let { gates[it]?.await() }
                if (childId != null) {
                    check(conversations.getConversationById(childId)?.config?.bridgeDelegation?.rootId == rootId) { "Cross-session route refused" }
                }
                when (frame.getValue("type").jsonPrimitive.content) {
                    "model_request" -> models.answer(frame)
                    "tool_request" -> tools.answer(frame)
                    else -> buildJsonObject {
                        put("type", "approval_reply"); put("id", frame.getValue("id"))
                        put("approved", false); put("reason", "Host tool authorization is required")
                    }
                }
            },
            onEvent = { onEvent(rootId, it) },
            onClosed = { appScope.launch { failSession(rootId) } },
        )
        try {
            val specs = turn.tools.map { tool -> BridgeToolSpec(
                tool.name, tool.description,
                // 宿主工具由 L3 宣告 schema：選擇器是框架欄位，也得由這邊一起給，LLL 才能原樣轉給模型
                BridgeJson.encodeToJsonElement(InputSchema.serializer(), tool.modelParameters()).jsonObject,
                requiresApproval = false, readOnly = tool.isReadOnly,
            ) }
            bridge.open(buildJsonObject {
                put("type", "open"); put("protocol", BRIDGE_PROTOCOL)
                put("session_id", rootId.toString()); put("agent_id", rootId.toString())
                put("tools", BridgeJson.encodeToJsonElement(ListSerializer(BridgeToolSpec.serializer()), specs))
                put("limits", buildJsonObject {
                    put("enable_subagents", true); put("host_subagents_only", true)
                    put("subagent_tool_approval", false); put("max_agent_depth", 3)
                    put("max_subagent_parallelism", turn.settings.subAgentMaxParallel.coerceIn(1, 8))
                    put("max_tool_parallelism", 1); put("max_steps", 256); put("tool_timeout_millis", 1_800_000)
                })
            }, specs.mapTo(mutableSetOf()) { it.name })
            sessions[rootId] = bridge
            return bridge
        } catch (e: Throwable) { bridge.close(); throw e }
    }

    private suspend fun onEvent(rootId: Uuid, event: BridgeAgentEvent) {
        check(event.agent.sessionId == rootId.toString()) { "Cross-session event refused" }
        val childId = Uuid.parse(event.agent.model)
        gates[childId]?.await()
        val child = conversations.getConversationById(childId) ?: return
        val delegation = child.config?.bridgeDelegation ?: return
        check(delegation.rootId == rootId)
        if (event.agent.uid != delegation.uid) return
        archives.save(rootId, childId, event)
        if (event.agent.terminal) releaseForeground(childId) else if (!foreground.containsKey(childId)) {
            val generationId = Uuid.random()
            if (ChatGenerationForegroundService.acquire(context, generationId, childId, SessionActivity.Generating)) {
                if (foreground.putIfAbsent(childId, generationId) != null) ChatGenerationForegroundService.release(context, generationId)
            }
        }
        archives.flush(rootId)
    }

    suspend fun awaitResult(parentConversationId: Uuid, childConversationId: Uuid, timeoutSeconds: Int = DEFAULT_SUB_AGENT_WAIT_SECONDS): String {
        val child = conversations.getConversationById(childConversationId) ?: return "Sub-agent conversation no longer exists."
        check(child.parentConversationId == parentConversationId) { "Conversation is not a direct child" }
        val rootId = child.config?.bridgeDelegation?.rootId ?: return "This sub-agent belongs to the retired runtime."
        archives.claim(childConversationId, parentConversationId)
        try {
            val result = withTimeoutOrNull(timeoutSeconds.coerceIn(30, 1800) * 1000L) {
                while (archives.get(childConversationId)?.snapshot?.terminal != true) {
                    if (!sessions.containsKey(rootId)) return@withTimeoutOrNull null
                    delay(100)
                }
                archives.get(childConversationId)
            } ?: return "Sub-agent is still running or was interrupted. Its completion is delivered automatically."
            val snapshot = result.snapshot
            val pending = result.pendingResults.firstOrNull { it.round == snapshot.round }
            return "${snapshot.status}: ${snapshot.output.ifEmpty { snapshot.error.orEmpty() }}\nConversation ID: $childConversationId" +
                pending?.let { "\n[bridge_result:${it.key}]" }.orEmpty()
        } finally {
            // Retain the claim until the parent persists this tool result or its generation ends.
            if (archives.get(childConversationId)?.snapshot?.terminal != true) {
                archives.release(childConversationId)
                archives.flush(rootId)
            }
        }
    }

    suspend fun listTree(parentConversationId: Uuid): String = buildString {
        val seen = mutableSetOf<Uuid>()
        suspend fun walk(parent: Uuid, depth: Int) {
            if (depth > 2 || !seen.add(parent)) return
            conversations.getChildConversationSummaries(parent).forEach {
                appendLine("${"  ".repeat(depth)}- ${it.title} (${it.subAgentState}): ${it.id}")
                walk(it.id, depth + 1)
            }
        }
        walk(parentConversationId, 0)
    }.ifBlank { "No sub-agents have been dispatched." }

    fun isManaged(id: Uuid): Boolean = archives.get(id) != null
    fun handleApproval(id: Uuid, call: String, approved: Boolean, reason: String, answer: String?): Boolean = approvals.complete(id, call, approved, reason, answer)

    /**
     * Open a bridge session that drives one root conversation itself.
     *
     * Batch 1 scope is a zero-tool turn: enough to prove a root turn crosses the bridge
     * and comes back as `turn_end`. Root tool execution needs the delegation layer widened
     * and belongs to the cutover (TRANS/06); until then a `tool_request` here is answered
     * with an error rather than left to time out.
     */
    internal suspend fun openRootSession(conversationId: Uuid): BridgeRootSession {
        recover()
        checkNotNull(conversations.getConversationById(conversationId)) {
            "Conversation was deleted"
        }
        roots.remove(conversationId)?.close()
        val scope = CoroutineScope(SupervisorJob(appScope.coroutineContext[Job]) + Dispatchers.IO)
        val root = BridgeRootSession.start(
            context = context,
            conversationId = conversationId,
            scope = scope,
            onModel = { frame -> models.answerRoot(conversationId, frame) },
            onClosed = { cause ->
                roots.remove(conversationId)
                appScope.launch { failSession(conversationId) }
            },
        )
        roots[conversationId] = root
        return root
    }

    /** Run one root turn, or fail if the conversation has no live root session. */
    internal suspend fun runRootTurn(conversationId: Uuid, input: String): BridgeTurnEnd =
        (roots[conversationId] ?: error("Root bridge session ended; start a new turn")).run(input)

    suspend fun control(conversationId: Uuid, action: String, message: String? = null) =
        controls.computeIfAbsent(conversationId) { Mutex() }.withLock {
            controlLocked(conversationId, action, message)
        }

    private suspend fun controlLocked(conversationId: Uuid, action: String, message: String?) {
        require(action in setOf("cancel", "send_message"))
        recover()
        val child = conversations.getConversationById(conversationId) ?: error("Sub-agent was deleted")
        val delegation = child.config?.bridgeDelegation ?: error("This is an archived legacy sub-agent")
        val session = sessions[delegation.rootId] ?: error(ARCHIVED_BRIDGE_TRANSCRIPT_MESSAGE)
        val current = try {
            session.command("query", buildJsonObject {
                put("parent_uid", delegation.parentUid)
                put("uid", delegation.uid)
            }).singleOrNull()
        } catch (e: IllegalStateException) {
            val archivedMessage = archivedBridgeTranscriptMessage(e.message) ?: throw e
            throw IllegalStateException(archivedMessage, e)
        } ?: error(ARCHIVED_BRIDGE_TRANSCRIPT_MESSAGE)
        if (action == "send_message") tools.resume(conversationId)

        val targetUid = resolveControlUid(
            action = action,
            current = current,
            delegationUid = delegation.uid,
            reroll = {
                tools.cancel(conversationId)
                session.command("control", buildJsonObject {
                    put("parent_uid", delegation.parentUid)
                    put("request", buildJsonObject {
                        put("uid", delegation.uid)
                        put("action", "reroll")
                        put("defer_start", true)
                    })
                }).single()
            },
            rememberReroll = { rerolled ->
                chat().updateBridgeConversation(conversationId) { currentConversation ->
                    val config = checkNotNull(currentConversation.config)
                    currentConversation.copy(
                        config = config.copy(bridgeDelegation = delegation.copy(uid = rerolled.uid))
                    )
                }
                archives.save(delegation.rootId, conversationId, BridgeAgentEvent(rerolled))
                tools.resume(conversationId)
            },
        )

        if (action == "cancel") {
            val descendants = mutableSetOf(delegation.uid)
            repeat(3) {
                archives.all()
                    .filter { it.rootId == delegation.rootId && it.snapshot.parentUid in descendants }
                    .forEach { descendants.add(it.snapshot.uid) }
            }
            archives.all()
                .filter { it.rootId == delegation.rootId && it.snapshot.uid in descendants }
                .forEach { tools.cancel(it.conversationId) }
        }
        session.command("control", buildJsonObject {
            put("parent_uid", delegation.parentUid)
            put("request", buildJsonObject {
                put("uid", targetUid)
                put("action", action)
                message?.let { put("message", it) }
            })
        }).forEach { onEvent(delegation.rootId, BridgeAgentEvent(it)) }
    }

    suspend fun recover() = recovery.withLock {
        if (!recovered) { archives.recover(); recovered = true }
    }
    suspend fun flushResults(parentId: Uuid) = archives.flush(parentId)
    suspend fun settleResults(parentId: Uuid) = archives.settle(parentId)
    suspend fun acknowledge(conversation: Conversation) = archives.acknowledge(conversation)
    suspend fun forget(id: Uuid) = archives.forget(id)

    suspend fun stop(id: Uuid) {
        val child = conversations.getConversationById(id)
        val delegation = child?.config?.bridgeDelegation
        if (delegation != null && sessions.containsKey(delegation.rootId)) {
            control(id, "cancel")
        } else if (sessions.containsKey(id) || roots.containsKey(id)) {
            failSession(id)
        }
    }

    private suspend fun failSession(rootId: Uuid) {
        roots.remove(rootId)?.close()
        sessions.remove(rootId)?.close()
        archives.all().filter { it.rootId == rootId && !it.snapshot.terminal }.forEach { archive ->
            tools.cancel(archive.conversationId)
            archives.save(rootId, archive.conversationId, BridgeAgentEvent(archive.snapshot.copy(status = "Failure", error = "Bridge process exited")))
            releaseForeground(archive.conversationId)
        }
        archives.flush(rootId)
    }

    private fun releaseForeground(id: Uuid) {
        foreground.remove(id)?.let { ChatGenerationForegroundService.release(context, it) }
    }

    override fun close() {
        roots.values.forEach { it.close() }
        roots.clear()
        sessions.values.forEach { it.close() }
        sessions.clear()
        foreground.keys.toList().forEach(::releaseForeground)
        models.close()
    }
}

internal const val ARCHIVED_BRIDGE_TRANSCRIPT_MESSAGE =
    "This sub-agent transcript is archived. Start a new task from the parent conversation."

internal fun archivedBridgeTranscriptMessage(queryError: String?): String? =
    ARCHIVED_BRIDGE_TRANSCRIPT_MESSAGE.takeIf {
        queryError == "sub-agent not found or not accessible to this parent agent"
    }

/**
 * 決定這次控制把命令下給哪一代 child。
 *
 * `Failure` / `Canceled` 的 child 要先由宿主 reroll 出新一代，uid 落到會話上才接得住消息；
 * `In pending` 和 `Completed` 直接沿用 delegation 的 uid。`reroll` 與 `rememberReroll`
 * 由呼叫方提供，測試才能不碰 Room 和活的 session。
 */
internal suspend fun resolveControlUid(
    action: String,
    current: BridgeAgentSnapshot,
    delegationUid: String,
    reroll: suspend () -> BridgeAgentSnapshot,
    rememberReroll: suspend (BridgeAgentSnapshot) -> Unit,
): String {
    if (action != "send_message" || !current.requiresRerollForContinuation) return delegationUid
    val rerolled = reroll()
    check(rerolled.rerollOf == delegationUid && rerolled.uid.isNotBlank()) {
        "Bridge returned an invalid reroll identity"
    }
    rememberReroll(rerolled)
    return rerolled.uid
}

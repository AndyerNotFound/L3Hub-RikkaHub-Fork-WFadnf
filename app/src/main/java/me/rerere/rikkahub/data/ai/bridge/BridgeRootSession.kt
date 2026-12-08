package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.uuid.Uuid

/**
 * One root conversation, driven by the bridge loop instead of the Kotlin one.
 *
 * This is the smallest thing that can carry a root turn: it opens a session, sends
 * `run`, and hands back the terminal `turn_end`. Tool execution for the root
 * conversation is deliberately *not* wired here — a root turn that needs a tool is
 * TRANS/06's cutover, and pretending otherwise would put a half-checked tool path in
 * front of real conversations. A `tool_request` that arrives anyway is answered with
 * an error instead of being left to time out.
 */
internal class BridgeRootSession(
    private val conversationId: Uuid,
    private val scope: CoroutineScope,
    private val onModel: suspend (JsonObject) -> JsonObject,
    private val onTool: suspend (JsonObject) -> JsonObject = { refuseRootTool(it) },
    private val onClosed: suspend (Throwable) -> Unit = {},
) : Closeable {
    private val closed = AtomicBoolean(false)
    private var session: BridgeSession? = null

    /**
     * Open the session and return the tool names the bridge actually registered.
     *
     * `system_prompt` stays absent on purpose: the host already prepends one when it
     * builds a step, and sending it here would leave the model with two. The same trap
     * is documented on the sub-agent open frame.
     */
    suspend fun open(
        transport: BridgeTransport,
        tools: List<BridgeToolSpec> = emptyList(),
        maxSteps: Int = ROOT_MAX_STEPS,
        toolTimeoutMillis: Long = ROOT_TOOL_TIMEOUT_MILLIS,
        maxToolParallelism: Int = ROOT_TOOL_PARALLELISM,
    ): Set<String> {
        check(!closed.get()) { "Root bridge session is closed" }
        check(session == null) { "Root bridge session is already open" }
        val created = BridgeSession(
            transport,
            CoroutineScope(SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.IO),
            onRequest = { frame ->
                when (frame.getValue("type").jsonPrimitive.content) {
                    "model_request" -> onModel(frame)
                    "tool_request" -> onTool(frame)
                    else -> denyApproval(frame)
                }
            },
            // A root session has no children, so no sub-agent event can belong to it.
            onEvent = {},
            onClosed = { cause ->
                closed.set(true)
                onClosed(cause)
            },
        )
        try {
            created.open(
                buildJsonObject {
                    put("type", "open")
                    put("protocol", BRIDGE_PROTOCOL)
                    put("session_id", conversationId.toString())
                    put("agent_id", conversationId.toString())
                    // Not `system_prompt`: see the doc comment above.
                    put(
                        "tools",
                        BridgeJson.encodeToJsonElement(
                            ListSerializer(BridgeToolSpec.serializer()),
                            tools,
                        ),
                    )
                    put("limits", buildJsonObject {
                        // The root owns no in-process hierarchy: dispatch stays a host tool,
                        // so a child still runs under this conversation's snapshot.
                        put("enable_subagents", false)
                        put("host_subagents_only", true)
                        put("max_steps", maxSteps)
                        put("max_tool_parallelism", maxToolParallelism)
                        put("tool_timeout_millis", toolTimeoutMillis)
                        // No `respect_read_only` yet: the vendored runtime predates TRANS/02,
                        // and `LoopLimits` is `deny_unknown_fields`, so sending it would get
                        // this whole frame refused. Batch 2 adds the field; whoever bumps
                        // the vendor copy adds the key here at the same time.
                    })
                },
                expectedTools = tools.mapTo(mutableSetOf()) { it.name },
            )
            session = created
            return created.toolNames
        } catch (e: Throwable) {
            created.close()
            throw e
        }
    }

    /** Drive one turn to its terminal frame. */
    suspend fun run(input: String): BridgeTurnEnd = requireSession().run(input)

    /** Cancel the live turn; the bridge still answers with a `turn_end`. */
    suspend fun abort() = requireSession().abort()

    /** Ask the bridge to stop after the current turn. */
    suspend fun shutdown() = requireSession().shutdown()

    private fun requireSession(): BridgeSession =
        checkNotNull(session) { "Root bridge session is not open" }

    override fun close() {
        if (!closed.getAndSet(true)) session?.close()
        session = null
    }

    companion object {
        /**
         * Start the bridge binary and open a root session in one step.
         *
         * The process is the only part that needs an Android context, so it lives here
         * rather than in the session: everything above this line is exercised by tests
         * against a scripted transport.
         */
        suspend fun start(
            context: android.content.Context,
            conversationId: Uuid,
            scope: CoroutineScope,
            onModel: suspend (JsonObject) -> JsonObject,
            onTool: suspend (JsonObject) -> JsonObject = { refuseRootTool(it) },
            onClosed: suspend (Throwable) -> Unit = {},
            tools: List<BridgeToolSpec> = emptyList(),
        ): BridgeRootSession {
            val root = BridgeRootSession(conversationId, scope, onModel, onTool, onClosed)
            try {
                root.open(BridgeProcess.start(context), tools)
                return root
            } catch (e: Throwable) {
                root.close()
                throw e
            }
        }
    }
}

/**
 * Answer a root tool request this session cannot honour.
 *
 * A refusal is a tool error the model can read and correct; silence would stall the
 * turn until the bridge's own deadline expired.
 */
private fun refuseRootTool(frame: JsonObject): JsonObject = buildJsonObject {
    put("type", "tool_reply")
    put("id", frame.getValue("id"))
    put("content", "This root bridge session does not execute tools yet")
    put("error", true)
}

/** Approvals are denied unless a caller supplies its own handler; silence is never consent. */
private fun denyApproval(frame: JsonObject): JsonObject = buildJsonObject {
    put("type", "approval_reply")
    put("id", frame.getValue("id"))
    put("approved", false)
    put("reason", "Root tool approval is not wired for this session")
}

/** Root turns are longer than a sub-agent round; the frame budget stays the same. */
internal const val ROOT_MAX_STEPS = 64
internal const val ROOT_TOOL_TIMEOUT_MILLIS = 1_800_000L
internal const val ROOT_TOOL_PARALLELISM = 4

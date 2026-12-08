package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.uuid.Uuid

/**
 * One process per root conversation. The reader always remains free to receive replies.
 *
 * The transport is an interface so the turn-correlation rules can be tested against a
 * scripted peer: the reader, the waiter table and the control-frame discipline are the
 * parts that break silently, and none of them need a native binary to exercise.
 */
internal class BridgeSession(
    private val process: BridgeTransport,
    private val scope: CoroutineScope,
    private val onRequest: suspend (JsonObject) -> JsonObject,
    private val onEvent: suspend (BridgeAgentEvent) -> Unit,
    private val onClosed: suspend (Throwable) -> Unit,
) : Closeable {
    private val ready = CompletableDeferred<JsonObject>()
    private val replies = ConcurrentHashMap<String, CompletableDeferred<BridgeSubAgentReply>>()
    private val requestIds = ConcurrentHashMap.newKeySet<String>()
    private val turnWaiters = ConcurrentHashMap<Long, CompletableDeferred<BridgeTurnEnd>>()
    private val events = Channel<BridgeAgentEvent>(64)
    private val startMutex = Mutex()
    private val turnMutex = Mutex()
    /**
     * The bridge's own 1-based turn counter, mirrored here.
     *
     * It must advance only after a `run` frame actually reaches the bridge: advancing
     * before the write leaves the host one id ahead for the rest of the session, and
     * every later turn then waits for a `turn_end` that will never arrive.
     */
    private val nextTurnId = AtomicLong(1)
    @Volatile private var opened = false
    var toolNames: Set<String> = emptySet()
        private set
    private val reader: Job = scope.launch {
        try {
            while (true) {
                val frame = process.read() ?: error("LLL-Agent bridge exited")
                when (frame["type"]?.jsonPrimitive?.contentOrNull) {
                    "ready" -> check(ready.complete(frame)) { "Duplicate bridge ready frame" }
                    "turn_end" -> {
                        val end = BridgeJson.decodeFromJsonElement(BridgeTurnEnd.serializer(), frame)
                        turnWaiters.remove(end.turnId)?.complete(end)
                    }
                    "sub_agent_reply" -> {
                        val reply = BridgeJson.decodeFromJsonElement(BridgeSubAgentReply.serializer(), frame)
                        replies.remove(reply.requestId)?.complete(reply)
                    }
                    "sub_agent_event" -> events.send(
                        BridgeJson.decodeFromJsonElement(BridgeAgentEvent.serializer(), frame)
                    )
                    "model_request", "tool_request", "approval_request" -> {
                        val id = frame["id"]?.jsonPrimitive?.contentOrNull ?: error("Bridge request has no id")
                        check(requestIds.add(id)) { "Duplicate bridge request id" }
                        scope.launch {
                            try {
                                val reply = onRequest(frame)
                                process.write(reply)
                            } catch (e: Exception) {
                                if (e is CancellationException) withContext(NonCancellable) {
                                    runCatching { process.write(canceledBridgeReply(frame)) }
                                } else onClosed(e)
                            }
                        }
                    }
                    "error" -> error("Bridge refused a frame: ${frame["kind"]}")
                    else -> error("Unsupported bridge frame")
                }
            }
        } catch (e: Throwable) {
            ready.completeExceptionally(e)
            replies.values.forEach { it.completeExceptionally(e) }
            replies.clear()
            turnWaiters.values.forEach { it.completeExceptionally(e) }
            turnWaiters.clear()
            events.close(e)
            process.close()
            if (e !is CancellationException) onClosed(e)
        }
    }
    private val eventConsumer = scope.launch {
        try {
            for (event in events) onEvent(event)
        } catch (e: Exception) {
            if (e !is CancellationException) onClosed(e)
        }
    }

    suspend fun open(frame: JsonObject, expectedTools: Set<String>) = startMutex.withLock {
        check(!opened) { "Bridge session is already open" }
        process.write(frame)
        val notice = withTimeout(30_000) { ready.await() }
        check(notice["protocol"]?.jsonPrimitive?.intOrNull == BRIDGE_PROTOCOL) { "Bridge protocol mismatch" }
        val tools = BridgeJson.decodeFromJsonElement(SetSerializer(String.serializer()), notice["tools"] ?: error("Missing ready.tools"))
        check(tools == expectedTools) { "Bridge registered an unexpected tool set" }
        toolNames = tools
        opened = true
    }

    /**
     * Drive one root turn and return its terminal frame.
     *
     * `turn_end` carries no request id, so turns are matched by their 1-based `turn_id`.
     * The counter is advanced only after the `run` frame reaches the bridge: a failed
     * write must not consume an id the bridge never issued, or every later turn would
     * wait on a `turn_end` that can never arrive.
     */
    suspend fun run(input: String): BridgeTurnEnd = turnMutex.withLock {
        check(opened) { "Bridge session is not ready" }
        val turnId = nextTurnId.get()
        val waiter = CompletableDeferred<BridgeTurnEnd>()
        check(turnWaiters.putIfAbsent(turnId, waiter) == null) { "Duplicate bridge turn id" }
        try {
            process.write(bridgeControlFrame("run", buildJsonObject { put("input", input) }))
            nextTurnId.set(turnId + 1)
            withTimeout(BRIDGE_TURN_TIMEOUT_MILLIS) { waiter.await() }
        } finally {
            turnWaiters.remove(turnId, waiter)
        }
    }

    suspend fun abort() {
        check(opened) { "Bridge session is not ready" }
        process.write(bridgeControlFrame("abort"))
    }

    suspend fun shutdown() {
        check(opened) { "Bridge session is not ready" }
        process.write(bridgeControlFrame("shutdown"))
    }

    suspend fun command(type: String, body: JsonObject): List<BridgeAgentSnapshot> {
        check(opened) { "Bridge session is not ready" }
        require(type in BRIDGE_COMMAND_TYPES) { "Unsupported bridge command: $type" }
        require("request_id" !in body && "type" !in body) { "Command body must not override control fields" }
        val id = Uuid.random().toString()
        val waiter = CompletableDeferred<BridgeSubAgentReply>()
        replies[id] = waiter
        try {
            process.write(buildJsonObject {
                put("type", type)
                put("request_id", id)
                body.forEach { (key, value) -> put(key, value) }
            })
            val reply = withTimeout(30_000) { waiter.await() }
            check(reply.error == null) { reply.error.orEmpty() }
            return reply.agents
        } finally {
            replies.remove(id, waiter)
        }
    }

    override fun close() {
        reader.cancel()
        eventConsumer.cancel()
        process.close()
        scope.cancel()
    }
}

/** A root turn is bounded like a sub-agent one. */
internal const val BRIDGE_TURN_TIMEOUT_MILLIS = 30 * 60 * 1000L
private val BRIDGE_COMMAND_TYPES = setOf("dispatch", "query", "control")

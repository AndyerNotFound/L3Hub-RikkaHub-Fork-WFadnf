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
import kotlin.uuid.Uuid

/** One process per root conversation. The reader always remains free to receive replies. */
internal class BridgeSession(
    private val process: BridgeProcess,
    private val scope: CoroutineScope,
    private val onRequest: suspend (JsonObject) -> JsonObject,
    private val onEvent: suspend (BridgeAgentEvent) -> Unit,
    private val onClosed: suspend (Throwable) -> Unit,
) : Closeable {
    private val ready = CompletableDeferred<JsonObject>()
    private val replies = ConcurrentHashMap<String, CompletableDeferred<BridgeSubAgentReply>>()
    private val requestIds = ConcurrentHashMap.newKeySet<String>()
    private val events = Channel<BridgeAgentEvent>(64)
    private val startMutex = Mutex()
    private var opened = false
    var toolNames: Set<String> = emptySet()
        private set
    private val reader: Job = scope.launch {
        try {
            while (true) {
                val frame = process.read() ?: error("LLL-Agent bridge exited")
                when (frame["type"]?.jsonPrimitive?.contentOrNull) {
                    "ready" -> check(ready.complete(frame)) { "Duplicate bridge ready frame" }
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

    suspend fun command(type: String, body: JsonObject): List<BridgeAgentSnapshot> {
        check(opened) { "Bridge session is not ready" }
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

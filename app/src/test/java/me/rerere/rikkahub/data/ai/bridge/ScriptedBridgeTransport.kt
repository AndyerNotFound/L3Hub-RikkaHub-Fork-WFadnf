package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A bridge peer that answers from a script.
 *
 * The session's reader, waiter table and control-frame discipline are the parts that
 * break silently, and none of them need a native binary to exercise. Recording every
 * frame the session writes is the point: the contract is about what crosses the pipe.
 */
internal class ScriptedBridgeTransport(
    private val tools: List<String> = emptyList(),
    private val workspaceTools: List<String> = emptyList(),
    private val protocol: Int = BRIDGE_PROTOCOL,
) : BridgeTransport {
    val written = mutableListOf<JsonObject>()
    private val incoming = Channel<JsonObject>(Channel.UNLIMITED)

    /** When set, the next `run` write throws instead of reaching the peer. */
    var failNextRunWrite = false

    /** Every `run` attempt, including the ones that never left this process. */
    var runAttempts = 0
    var closed = false

    override suspend fun read(): JsonObject? = incoming.receive()

    override suspend fun write(frame: JsonObject) {
        if (frame["type"]?.jsonPrimitive?.content == "run") {
            runAttempts += 1
            if (failNextRunWrite) {
                failNextRunWrite = false
                error("peer went away")
            }
        }
        written += frame
    }

    fun deliver(frame: JsonObject) {
        check(incoming.trySend(frame).isSuccess) { "the scripted peer stopped accepting frames" }
    }

    fun ready() = deliver(
        buildJsonObject {
            put("type", "ready")
            put("protocol", protocol)
            put("session_id", "root")
            put("agent_id", "root")
            put("tools", JsonArray(tools.map(::JsonPrimitive)))
            put("workspace_tools", JsonArray(workspaceTools.map(::JsonPrimitive)))
        },
    )

    fun turnEnd(turnId: Long, output: String = "done", status: String = "completed") = deliver(
        buildJsonObject {
            put("type", "turn_end")
            put("turn_id", turnId)
            put("status", status)
            put("output", output)
        },
    )

    fun framesOf(type: String): List<JsonObject> =
        written.filter { it["type"]?.jsonPrimitive?.content == type }

    override fun close() {
        closed = true
        incoming.close()
    }
}

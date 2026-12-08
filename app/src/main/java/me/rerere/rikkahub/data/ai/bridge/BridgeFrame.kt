package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Assistant
import kotlin.uuid.Uuid

internal const val BRIDGE_PROTOCOL = 3
internal const val BRIDGE_FRAME_BYTES = 16 * 1024 * 1024
internal const val BRIDGE_BODY_BYTES = 8 * 1024 * 1024
@OptIn(ExperimentalSerializationApi::class)
internal val BridgeJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/** Stored inside the existing conversation config column; no database migration. */
@Serializable
data class BridgeDelegation(
    val rootId: Uuid,
    val uid: String,
    val parentUid: String,
    val allowedTools: Set<String>,
    val capabilitySnapshot: Assistant,
    val allowBuiltInSearch: Boolean = false,
)

@Serializable
internal data class BridgeToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
    @SerialName("requires_approval") val requiresApproval: Boolean = false,
    @SerialName("read_only") val readOnly: Boolean = false,
)

@Serializable
internal data class BridgeMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<BridgeToolCall> = emptyList(),
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null,
    @SerialName("provider_metadata") val providerMetadata: JsonObject? = null,
)

@Serializable
internal data class BridgeToolCall(
    val id: String,
    val type: String = "function",
    val function: BridgeFunction,
)

@Serializable
internal data class BridgeFunction(val name: String, val arguments: String)

@Serializable
internal data class BridgeAgentSnapshot(
    val uid: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("parent_uid") val parentUid: String,
    val name: String,
    val task: String,
    val model: String,
    @SerialName("allowed_tools") val allowedTools: List<String>,
    val status: String,
    @SerialName("task_uid") val taskUid: String? = null,
    @SerialName("task_uids") val taskUids: List<String> = emptyList(),
    val round: Long = 0,
    val output: String = "",
    val error: String? = null,
    val approvals: List<JsonObject> = emptyList(),
    @SerialName("reroll_of") val rerollOf: String? = null,
) {
    val terminal: Boolean get() = status != "In pending"
    val requiresRerollForContinuation: Boolean get() = status == "Failure" || status == "Canceled"
    val state: String get() = when (status) {
        "Completed" -> "completed"
        "In pending" -> "running"
        else -> "failed"
    }
}

@Serializable
internal data class BridgeSubAgentReply(
    @SerialName("request_id") val requestId: String,
    val agents: List<BridgeAgentSnapshot> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class BridgeAgentEvent(
    val agent: BridgeAgentSnapshot,
    val messages: List<BridgeMessage> = emptyList(),
)

@Serializable
internal data class BridgeArchive(
    val conversationId: Uuid,
    val rootId: Uuid,
    val snapshot: BridgeAgentSnapshot,
    val messages: List<BridgeMessage> = emptyList(),
    val deliveredRound: Long = 0,
    val deliveredRoundsByAgent: Map<String, Long> = emptyMap(),
    val pendingResults: List<BridgeRoundResult> = emptyList(),
)

@Serializable
internal data class BridgeRoundResult(
    val key: String,
    val round: Long,
    val text: String,
    @SerialName("agent_uid") val agentUid: String = "",
)

/** Terminal frame of one root-loop turn. */
@Serializable
internal data class BridgeTurnEnd(
    @SerialName("turn_id") val turnId: Long,
    val status: String,
    val output: String = "",
    val error: String? = null,
    val steps: Long = 0,
    val retries: Long = 0,
    val usage: BridgeUsage = BridgeUsage(),
    val compactions: List<JsonObject> = emptyList(),
)

@Serializable
internal data class BridgeUsage(
    @SerialName("prompt_tokens") val promptTokens: Long = 0,
    @SerialName("completion_tokens") val completionTokens: Long = 0,
    @SerialName("cached_tokens") val cachedTokens: Long = 0,
    @SerialName("cache_write_tokens") val cacheWriteTokens: Long = 0,
)

/**
 * Control frames carry no id: Rust rejects unknown keys on `run` / `abort` / `shutdown`,
 * so a stray `request_id` would get the whole frame refused.
 */
internal fun bridgeControlFrame(type: String, body: JsonObject = JsonObject(emptyMap())): JsonObject {
    val allowedKeys = when (type) {
        "run" -> setOf("input")
        "abort", "shutdown" -> emptySet()
        else -> error("Unsupported bridge control frame: $type")
    }
    require(body.keys.all { it in allowedKeys }) { "Unexpected fields for bridge control frame: $type" }
    return buildJsonObject {
        put("type", JsonPrimitive(type))
        body.forEach { (key, value) -> put(key, value) }
    }
}

package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Resolve a canceled request without leaving the native worker waiting for its deadline. */
internal fun canceledBridgeReply(request: JsonObject): JsonObject = buildJsonObject {
    put("id", request.getValue("id"))
    when (request.getValue("type").jsonPrimitive.content) {
        "model_request" -> {
            put("type", "model_reply")
            put("error", buildJsonObject { put("kind", "fatal"); put("detail", "Host request canceled") })
        }
        "tool_request" -> {
            put("type", "tool_reply")
            put("error", true)
            put("content", "Host tool canceled")
        }
        "approval_request" -> {
            put("type", "approval_reply")
            put("approved", false)
            put("reason", "Host request canceled")
        }
        else -> error("Unsupported bridge request")
    }
}

package me.rerere.ai.provider.providers.openai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.ui.InvalidToolCallIdentityException
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.requireProtocolToolCallId
import me.rerere.ai.ui.requireUniqueToolCallIds

/** Complete calls must carry the original protocol ID. Never substitute an empty or invented ID. */
internal fun parseChatCompletionsToolCalls(calls: JsonArray): List<UIMessagePart.Tool> {
    val parsed = calls.map { element ->
        val call = element as? JsonObject ?: throw InvalidToolCallIdentityException("tool call must be an object")
        val type = call["type"].stringOrNull()
        require(type == null || type == "function") { "Tool call type is not supported" }
        val id = requireProtocolToolCallId(protocolIdOrNull(call["id"]))
        val function = call["function"] as? JsonObject
            ?: throw InvalidToolCallIdentityException("tool call function must be an object")
        UIMessagePart.Tool(
            toolCallId = id,
            toolName = function["name"].stringOrNull().orEmpty(),
            input = function["arguments"].stringOrNull().orEmpty(),
        )
    }
    requireUniqueToolCallIds(parsed)
    return parsed
}

/** One stream index owns one protocol ID, and one ID belongs to exactly one stream index. */
internal class ChatCompletionsToolCallIds {
    private val idsByIndex = mutableMapOf<Int, String>()
    private val indexesById = mutableMapOf<String, Int>()

    fun resolveWithoutIndex(fallbackIndex: Int, rawId: JsonElement?): String {
        val supplied = protocolIdOrNull(rawId)
        if (supplied != null) {
            indexesById[supplied]?.let { return resolve(it, rawId) }
        } else if (idsByIndex.size > 1) {
            // Array position is not a stable call index when a relay streams only one parallel delta.
            throw InvalidToolCallIdentityException("parallel stream continuation has no ID or index")
        } else {
            idsByIndex.keys.singleOrNull()?.let { return resolve(it, rawId) }
        }
        return resolve(fallbackIndex, rawId)
    }

    fun resolve(index: Int, rawId: JsonElement?): String {
        if (index < 0) throw InvalidToolCallIdentityException("negative stream tool index")
        val supplied = protocolIdOrNull(rawId)
        val existing = idsByIndex[index]
        if (existing != null && supplied != null && supplied != existing) {
            throw InvalidToolCallIdentityException("protocol ID changed within a stream call")
        }
        val id = requireProtocolToolCallId(existing ?: supplied)
        val owner = indexesById[id]
        if (owner != null && owner != index) {
            throw InvalidToolCallIdentityException("duplicate protocol ID across stream tool indexes")
        }
        idsByIndex[index] = id
        indexesById[id] = index
        return id
    }
}

private fun protocolIdOrNull(value: JsonElement?): String? = when (value) {
    null, JsonNull -> null
    is JsonPrimitive -> value.takeIf { it.isString }?.content
        ?: throw InvalidToolCallIdentityException("protocol ID must be a string")
    else -> throw InvalidToolCallIdentityException("protocol ID must be a string")
}

private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

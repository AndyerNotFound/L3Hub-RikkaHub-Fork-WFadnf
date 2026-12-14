package me.rerere.ai.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.boundedJsonShape
import me.rerere.ai.util.json

/** Runs before key failover and protocol conversion, never on persisted messages or HTTP headers. */
internal class ContentFilteringProvider<T : ProviderSetting>(
    private val delegate: Provider<T>,
) : Provider<T> by delegate {
    override suspend fun generateText(
        providerSetting: T,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult = delegate.generateText(providerSetting, filtered(providerSetting, messages), params)

    override suspend fun streamText(
        providerSetting: T,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> = delegate.streamText(providerSetting, filtered(providerSetting, messages), params)

    private suspend fun filtered(setting: T, messages: List<UIMessage>): List<UIMessage> {
        if (!setting.guard.defaultContentFilter) return messages
        return withContext(Dispatchers.Default) {
            val filter = MessageFilter(setting)
            messages.map { message -> message.copy(parts = message.parts.mapNotNull(filter::maskPart)) }
        }
    }
}

private class MessageFilter(setting: ProviderSetting) {
    // Also catch provider-specific opaque keys that have no recognizable prefix. Never retain across requests.
    private val knownKeys = (setting as? ProviderSetting.ApiKey)?.availableKeys.orEmpty()
        .filter { it.length >= 8 }.sortedByDescending { it.length }

    private fun text(value: String): String {
        val masked = knownKeys.fold(value) { current, key ->
            if (key in current) current.replace(key, SensitiveTextFilter.API_KEY) else current
        }
        return SensitiveTextFilter.mask(masked)
    }

    @Suppress("DEPRECATION")
    fun maskPart(part: UIMessagePart): UIMessagePart? = when (part) {
        is UIMessagePart.Text -> part.copy(text = messageText(part.text))
        is UIMessagePart.Notice -> part.copy(text = text(part.text))
        is UIMessagePart.Reasoning -> {
            val masked = text(part.reasoning)
            // A signed thinking block cannot be edited and replayed under the original signature.
            if (masked != part.reasoning && part.metadata?.containsKey("signature") == true) null
            else part.copy(reasoning = masked, metadata = part.metadata?.let(::replayMetadata))
        }
        is UIMessagePart.Tool -> part.copy(
            input = arguments(part.input),
            output = part.output.mapNotNull(::maskPart),
        )
        is UIMessagePart.ServerTool -> part.copy(
            input = part.input?.let { maskJson(it) },
            output = part.output?.let { maskJson(it) },
            metadata = part.metadata?.let(::replayMetadata),
        )
        is UIMessagePart.ToolCall -> part.copy(arguments = arguments(part.arguments))
        is UIMessagePart.ToolResult -> part.copy(content = maskJson(part.content), arguments = maskJson(part.arguments))
        else -> part // Local file references and binary media must remain usable by the encoder.
    }

    // Providers can replay raw server tool results and reasoning details instead of the displayed text.
    private fun replayMetadata(metadata: JsonObject) = JsonObject(metadata.mapValues { (field, value) ->
        when (field) {
            "server_tool_call", "server_tool_result", "openrouter_reasoning_details" -> maskJson(value, replay = true)
            else -> value
        }
    })

    // Tool output often contains serialized JSON. Preserve its types and escapes when replacing values.
    private fun messageText(value: String): String {
        val first = value.firstOrNull { !it.isWhitespace() }
        if ((first == '{' || first == '[') && boundedJsonShape(value)) return maskSerializedJson(value)
        return text(value)
    }

    private fun arguments(input: String): String {
        if (input.isBlank()) return input
        if (!boundedJsonShape(input)) return "{}"
        return maskSerializedJson(input)
    }

    private fun maskSerializedJson(input: String): String {
        val parsed = try {
            json.parseToJsonElement(input)
        } catch (_: SerializationException) {
            return text(input)
        }
        val masked = maskJson(parsed)
        return if (masked == parsed) input else masked.toString()
    }

    private fun maskJson(value: JsonElement, replay: Boolean = false): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.mapValues { (field, child) ->
            when {
                replay && field in protocolFields -> child
                child != JsonNull && SensitiveTextFilter.isSecretField(field) -> JsonPrimitive(SensitiveTextFilter.SECRET)
                else -> maskJson(child, replay)
            }
        })
        is JsonArray -> JsonArray(value.map { maskJson(it, replay) })
        is JsonPrimitive -> {
            val masked = text(value.content)
            if (masked == value.content) value else JsonPrimitive(masked)
        }
    }

    private companion object {
        val protocolFields = setOf(
            "id", "call_id", "tool_use_id", "type", "signature", "thoughtSignature", "encrypted_content",
        )
    }
}

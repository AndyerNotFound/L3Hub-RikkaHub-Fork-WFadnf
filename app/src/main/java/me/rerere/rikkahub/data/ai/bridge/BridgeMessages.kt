package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/** Keep provider replay data in the host; the bridge receives only opaque host references. */
internal object BridgeMessages {
    fun plain(message: UIMessage): BridgeMessage {
        require(message.role == MessageRole.USER || message.role == MessageRole.ASSISTANT) {
            "Sub-agent presets accept only user and assistant messages"
        }
        require(message.parts.all { it is UIMessagePart.Text }) { "Sub-agent presets must contain text only" }
        return BridgeMessage(message.role.name.lowercase(), message.toText())
    }

    fun encode(message: UIMessage, hostReference: String? = null): BridgeMessage = BridgeMessage(
        role = message.role.name.lowercase(),
        content = message.toText().ifEmpty { null },
        toolCalls = message.getTools().map {
            BridgeToolCall(it.toolCallId, function = BridgeFunction(it.toolName, it.input))
        },
        providerMetadata = hostReference?.let { reference -> buildJsonObject { put("l3hub", reference) } },
    )

    /** A reused call id belongs to the latest occurrence, never to an earlier decision. */
    fun updateLastTool(
        messages: List<UIMessage>,
        expected: UIMessagePart.Tool,
        transform: (UIMessagePart.Tool) -> UIMessagePart.Tool,
    ): List<UIMessage> {
        val messageIndex = messages.indexOfLast { message ->
            message.getTools().any { it.toolCallId == expected.toolCallId }
        }
        if (messageIndex < 0) return messages
        val message = messages[messageIndex]
        val partIndex = message.parts.indices.filter { index ->
            (message.parts[index] as? UIMessagePart.Tool)?.toolCallId == expected.toolCallId
        }.singleOrNull() ?: return messages
        val tool = message.parts[partIndex] as UIMessagePart.Tool
        val sameArguments = tool.input == expected.input || runCatching {
            BridgeJson.parseToJsonElement(tool.input) == BridgeJson.parseToJsonElement(expected.input)
        }.getOrDefault(false)
        if (tool.toolName != expected.toolName || !sameArguments || tool.isExecuted) return messages
        return messages.toMutableList().also { updated ->
            updated[messageIndex] = message.copy(parts = message.parts.toMutableList().also {
                it[partIndex] = transform(tool)
            })
        }
    }

    fun decode(
        messages: List<BridgeMessage>,
        previous: List<UIMessage> = emptyList(),
        replay: (String) -> UIMessage? = { null },
    ): List<UIMessage> {
        val result = mutableListOf<UIMessage>()
        // A model can reuse call ids in later turns. Match each occurrence and its arguments.
        val hostTools = previous.flatMap { it.getTools() }
            .groupBy { Triple(it.toolCallId, it.toolName, it.input) }
            .mapValues { (_, tools) -> ArrayDeque(tools) }
        messages.forEach { message ->
            if (message.role == "tool") {
                val index = result.indexOfLast { it.getTools().any { part -> part.toolCallId == message.toolCallId } }
                if (index >= 0) result[index] = result[index].copy(parts = result[index].parts.map {
                    if (it is UIMessagePart.Tool && it.toolCallId == message.toolCallId) {
                        if (it.isExecuted) it else it.copy(output = listOf(UIMessagePart.Text(message.content.orEmpty())))
                    } else it
                })
            } else {
                val reference = (message.providerMetadata?.get("l3hub") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val restored = reference?.let { ref -> previous.firstOrNull { it.id.toString() == ref } ?: replay(ref) }
                val decoded = restored ?: UIMessage(
                    role = when (message.role) {
                        "system" -> MessageRole.SYSTEM
                        "user" -> MessageRole.USER
                        "assistant" -> MessageRole.ASSISTANT
                        else -> error("Unsupported bridge message role")
                    },
                    parts = buildList {
                        message.content?.takeIf { it.isNotEmpty() }?.let { add(UIMessagePart.Text(it)) }
                        message.toolCalls.forEach { add(UIMessagePart.Tool(it.id, it.function.name, it.function.arguments)) }
                    },
                )
                result += decoded.copy(parts = decoded.parts.map { part ->
                    if (part is UIMessagePart.Tool) {
                        hostTools[Triple(part.toolCallId, part.toolName, part.input)]?.removeFirstOrNull() ?: part
                    } else part
                })
            }
        }
        return result
    }
}

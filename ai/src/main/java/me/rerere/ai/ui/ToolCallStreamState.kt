package me.rerere.ai.ui

/** Per-response local addresses; no delta or server-supplied output can mutate an older round. */
internal class ToolCallStreamState {
    private val locations = mutableMapOf<String, ToolCallLocation>()

    fun start(message: UIMessage, chunk: StreamChunk.ToolCallStart): UIMessage {
        val id = requireProtocolToolCallId(chunk.id)
        if (id in locations || message.parts.any { it is UIMessagePart.Tool && it.toolCallId == id }) {
            throw InvalidToolCallIdentityException("duplicate protocol ID in stream")
        }
        val updated = message.copy(parts = message.parts + UIMessagePart.Tool(
            toolCallId = id,
            toolName = chunk.toolName,
            input = "",
            metadata = chunk.metadata,
        ))
        locations[id] = ToolCallLocation(message.id, message.parts.size)
        return updated
    }

    fun delta(message: UIMessage, chunk: StreamChunk.ToolCallDelta): UIMessage = update(message, chunk.id) { tool ->
        tool.copy(
            toolName = tool.toolName + chunk.toolNameDelta,
            input = tool.input + chunk.inputDelta,
            metadata = chunk.metadata ?: tool.metadata,
        )
    }

    fun output(message: UIMessage, chunk: StreamChunk.ToolCallOutput): UIMessage = update(message, chunk.id) { tool ->
        tool.copy(output = listOf(UIMessagePart.Text(chunk.output)))
    }

    private fun update(
        message: UIMessage,
        id: String,
        transform: (UIMessagePart.Tool) -> UIMessagePart.Tool,
    ): UIMessage {
        requireProtocolToolCallId(id)
        val location = locations[id] ?: throw InvalidToolCallIdentityException("stream event without a current call")
        return message.updateToolAt(location) { tool ->
            if (tool.toolCallId != id) throw InvalidToolCallIdentityException("stale stream call location")
            transform(tool)
        } ?: throw InvalidToolCallIdentityException("stale stream message or part")
    }

    fun clear() = locations.clear()
}

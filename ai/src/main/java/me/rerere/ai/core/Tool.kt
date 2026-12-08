package me.rerere.ai.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

@Serializable
data class Tool(
    val name: String,
    val description: String,
    val parameters: () -> InputSchema? = { null },
    val systemPrompt: (model: Model, messages: List<UIMessage>) -> String = { _, _ -> "" },
    val needsApproval: (JsonElement) -> Boolean = { false },
    // 只读工具在同一批里可以并发执行；写操作和网络副作用工具保持串行
    val isReadOnly: Boolean = false,
    val execute: suspend (JsonElement) -> List<UIMessagePart>,
    // 执行结果分类独立于并发调度
    val resultType: ToolResultType = if (isReadOnly) ToolResultType.READ else ToolResultType.WRITE,
    val resultTypeForArguments: (JsonElement) -> ToolResultType = { resultType },
)

@Serializable
enum class ToolResultType {
    READ,
    WRITE,
}

@Serializable
sealed class InputSchema {
    @Serializable
    @SerialName("object")
    data class Obj(
        val properties: JsonObject,
        val required: List<String>? = null,
    ) : InputSchema()
}

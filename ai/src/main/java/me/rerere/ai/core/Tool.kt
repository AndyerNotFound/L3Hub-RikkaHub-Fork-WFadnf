package me.rerere.ai.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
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
    // 带 result_selector 的调用可选择保留工具原始输出，供模型请求视图筛选；只在本地执行，不序列化。
    @Transient
    val executeWithResultSelector: (suspend (JsonElement) -> List<UIMessagePart>)? = null,
    /**
     * 这个工具只是等一个外部结果（子代理、后台命令），自己几乎不占执行资源。
     *
     * 等待型工具不占用发件箱名额：否则上限调到 1 时，等子代理的工具会占着唯一名额，
     * 子代理永远排不进来。
     */
    @Transient
    val waitsForExternalResult: Boolean = false,
    /** 是否等待外部结果要看参数时用这个（比如 dispatch 的 wait=true） */
    @Transient
    val waitsForExternalResultForArguments: (JsonElement) -> Boolean = { waitsForExternalResult },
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

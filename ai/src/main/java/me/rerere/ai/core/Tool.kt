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
     * 这次调用的结果要不要完整回传。
     *
     * null 表示跟随提供商的「回传工具调用详情」；false 时即使提供商开着也只回传失败信息与调用参数，
     * 用来把单个工具（比如整段文件写入）挡在上下文之外。
     *
     * 做成按参数求值是因为同一个工具可能落在多个工作区上，各工作区可以有不同的设置。
     */
    @Transient
    val returnDetailsForArguments: (JsonElement) -> Boolean? = { null },
    /** 有没有装 [returnDetailsForArguments]；false 时投影可以跳过参数解析走快路径。 */
    @Transient
    val hasReturnDetailsOverride: Boolean = false,
    /**
     * 允许模型使用的结果查询方式；null 表示不受限（完整的 [RESULT_SELECTOR_SCHEMA]）。
     *
     * 非空时只允许这些查询方式；空集合不注入选择器并禁止使用。执行前与历史投影都须校验，
     * 不能只依赖 schema。单工具关闭正文回传时，选择器也不能覆盖回传设置。
     */
    @Transient
    val resultSelectorModes: Set<ResultQueryMode>? = null,
    /**
     * 两次调用之间至少间隔多少「工具调用轮次」，1 表示不限制。
     *
     * 轮次由 agent 循环按「一批工具调用」计数；还没到间隔的调用直接拿到一句英文提示，不执行。
     * 按参数求值：同一个工具可能落在多个工作区上，各工作区可以有不同的设置。
     */
    @Transient
    val minRoundsForArguments: (JsonElement) -> Int = { 1 },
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
    /**
     * Optional result-aware return policy, for tools whose target is stored in result metadata.
     *
     * When present this replaces [returnDetailsForArguments] during model projection, including
     * saved history. null follows the caller's default; exceptions suppress details rather than
     * falling back to a potentially unrelated argument-based target. Never serialized.
     */
    @Transient
    val returnDetailsForResult: ((JsonElement, List<UIMessagePart>) -> Boolean?)? = null,
    /** Resolve a bounded selected view from managed original output; only called after return policy checks. */
    @Transient
    val projectSelectedResult: ((List<UIMessagePart>, JsonElement, Set<ResultQueryMode>?) -> List<UIMessagePart>)? = null,
    /** Size of the real source (not its preview), charged on cache hits too. Negative means invalid/oversized. */
    @Transient
    val selectedResultInputBytes: ((List<UIMessagePart>) -> Int)? = null,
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

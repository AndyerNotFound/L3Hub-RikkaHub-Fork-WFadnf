package me.rerere.ai.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

@Serializable
data class Tool(
    val name: String,
    val description: String,
    val parameters: () -> InputSchema? = { null },
    val systemPrompt: (model: Model, messages: List<UIMessage>) -> String = { _, _ -> "" },
    val needsApproval: (JsonElement) -> Boolean = { false },
    /** 审批其实是等用户作答（比如提问），只能由用户本人处理，不交给自动审核 */
    val requiresUserInput: Boolean = false,
    // 只读工具在同一批里可以并发执行；写操作和网络副作用工具保持串行
    val isReadOnly: Boolean = false,
    val execute: suspend (JsonElement) -> List<UIMessagePart>,
    // 执行结果分类独立于并发调度
    val resultType: ToolResultType = if (isReadOnly) ToolResultType.READ else ToolResultType.WRITE,
    val resultTypeForArguments: (JsonElement) -> ToolResultType = { resultType },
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
     * 两次调用之间至少间隔多少「工具调用轮次」，1 表示不限制。
     *
     * 轮次由 agent 循环按「一批工具调用」计数；还没到间隔的调用直接拿到一句英文提示，不执行。
     * 按参数求值：同一个工具可能落在多个工作区上，各工作区可以有不同的设置。
     */
    @Transient
    val minRoundsForArguments: (JsonElement) -> Int = { 1 },
    /**
     * 这个工具只是等一个外部结果（例如后台命令），自己几乎不占执行资源。
     *
     * 等待型工具不占用发件箱名额：否则上限调到 1 时，等待本身会占着唯一名额，
     * 外部任务永远排不进来。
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
    /** 仅用于本地预览区分同名 MCP 服务，随工具覆写的 copy 保留，不进入模型请求。 */
    @Transient
    val mcpServerId: Uuid? = null,
    /** 审批时复用执行端的目标选择器，不把其他工作区的目录送给审核模型。 */
    @Transient
    val workspaceIdForArguments: ((JsonElement) -> String?)? = null,
    /** 只管当前会话收件箱，和发件箱的读写互斥、外部等待、结果详情策略无关。 */
    @Transient
    val inboxModeForArguments: (JsonElement) -> ToolInboxMode = { ToolInboxMode.BLOCKING },
)

enum class ToolInboxMode {
    /** 本批调用直接交回结果。批次提交前收件箱只收不发。 */
    BLOCKING,

    /** 工具只返回启动回执，后续结果由生产者投递到收件箱。 */
    BYPASS,
}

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

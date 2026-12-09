package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.JsonElement
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.knownToolResultType
import me.rerere.ai.ui.projectToolResultForModel
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME

internal data class HostToolOutcome(val decision: ToolApprovalState, val output: List<UIMessagePart>) {
    /** 拒绝和执行失败都算失败：两者都要把原因交回 LLL，成功的写入则只交回执。 */
    val failed: Boolean get() = decision is ToolApprovalState.Denied || hasToolError(output)

    /**
     * 交回 LLL 的内容。
     *
     * [tool] 为空说明这次调用在解析出工具定义之前就结束了（超时、被取消），此时只能按名字判断读写；
     * 认不出来就按写入处理，宁可少回传。
     *
     * [resultSelector] 是模型附在这次调用上的选择器（LLL 已从参数里剥掉，单独传过来）。有它时回传未经裁减的完整
     * 结果：请求侧会按选择器缩窄视图，这里若先压成回执，选择器就无从选起。失败照旧走失败路径。
     */
    fun modelOutput(
        args: JsonElement,
        toolName: String,
        tool: Tool?,
        includeDetails: Boolean,
        resultSelector: JsonElement? = null,
    ): List<UIMessagePart> {
        if (resultSelector != null && !failed) return output
        return projectToolResultForModel(
            input = args.toString(),
            output = output,
            resultType = tool?.let { definition ->
                runCatching { definition.resultTypeForArguments(args) }.getOrNull()
            } ?: knownToolResultType(toolName, args),
            includeDetails = includeDetails,
            executionError = failed,
        )
    }
}

/** Re-resolve after approval, including changes to permissions while a dialog was open. */
internal suspend fun executeHostTool(
    args: JsonElement,
    resolve: suspend () -> Tool,
    approve: suspend () -> ToolApprovalState,
    // 帶選擇器的調用要留住完整結果：請求側才有東西可選，截斷後再選就少了一段
    keepFullResult: Boolean = false,
): HostToolOutcome {
    var decision: ToolApprovalState = ToolApprovalState.Auto
    val initial = resolve()
    if (runCatching { initial.needsApproval(args) }.getOrDefault(true)) decision = approve()
    var current = resolve()
    if (decision == ToolApprovalState.Auto && runCatching { current.needsApproval(args) }.getOrDefault(true)) {
        decision = approve()
        current = resolve()
    }
    val output = when (val answer = decision) {
        is ToolApprovalState.Denied -> listOf(UIMessagePart.Text("Tool denied: ${answer.reason}"))
        is ToolApprovalState.Answered -> {
            check(current.name == ASK_USER_TOOL_NAME) { "An answer cannot authorize tool execution" }
            listOf(UIMessagePart.Text(answer.answer))
        }
        ToolApprovalState.Auto, ToolApprovalState.Approved -> {
            check(current.name != ASK_USER_TOOL_NAME) { "ask_user requires an answer" }
            val run = if (keepFullResult) {
                current.executeWithResultSelector ?: current.execute
            } else {
                current.execute
            }
            run(args)
        }
        ToolApprovalState.Pending -> error("Tool approval is still pending")
    }
    return HostToolOutcome(decision, output.ifEmpty { listOf(UIMessagePart.Text("Tool completed")) })
}

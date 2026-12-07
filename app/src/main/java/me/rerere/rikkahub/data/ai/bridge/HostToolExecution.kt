package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.JsonElement
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME

internal data class HostToolOutcome(val decision: ToolApprovalState, val output: List<UIMessagePart>)

/** Re-resolve after approval, including changes to permissions while a dialog was open. */
internal suspend fun executeHostTool(
    args: JsonElement,
    resolve: suspend () -> Tool,
    approve: suspend () -> ToolApprovalState,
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
            current.execute(args)
        }
        ToolApprovalState.Pending -> error("Tool approval is still pending")
    }
    return HostToolOutcome(decision, output.ifEmpty { listOf(UIMessagePart.Text("Tool completed")) })
}

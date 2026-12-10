package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.ToolExecutionStatus
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.withToolExecutionStatus
import me.rerere.workspace.WorkspaceCommandResult

/** 在 stdout/stderr 进入截断和结果投影之前记录执行状态。 */
internal fun WorkspaceCommandResult.toToolOutput(workspaceName: String): UIMessagePart.Text =
    UIMessagePart.Text(
        buildJsonObject {
            put("exitCode", exitCode)
            // 命令输出是用户数据，不能套路径遮罩；真正的退出状态单独保存在 metadata。
            put("stdout", stdout)
            put("stderr", stderr)
            put("timedOut", timedOut)
            if (truncated) put("truncated", true)
            put("workspace", workspaceName)
        }.toString()
    ).withToolExecutionStatus(
        ToolExecutionStatus(exitCode = exitCode, timedOut = timedOut, stderr = stderr)
    )

package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.mergedForSharedTool
import me.rerere.rikkahub.data.model.runtimeSetting

/**
 * 把工作区里存的运行期设置盖到工具定义上。
 *
 * 一个工具可能同时挂在多个工作区上，而定义只有一份，所以两件事分开做：
 * - 限流是「定义级」的：多个工作区的值取最严格的那一档（见 [mergedForSharedTool]）；
 * - 回传是「调用级」的：调用真正落到哪个工作区，就按那个工作区的设置算，因此按参数求值。
 *
 * 设置按工具自己的名字查，不按 [WorkspaceToolTargets.toolName]：`workspace_shell_output` 与
 * `workspace_shell_kill` 共用 shell 的目标集合，但没配过时回落到 `workspace_shell` 的设置，
 * 否则关掉 shell 的正文回传还得再单独关两次。
 */
internal fun Tool.withWorkspaceRuntime(targets: WorkspaceToolTargets): Tool {
    val toolName = name
    val merged = targets.enabled.map { it.runtimeFor(toolName) }.mergedForSharedTool()
    val resolveId: (JsonElement) -> String? = { args ->
        (args as? JsonObject)?.let { targets.resolve(it).id }
    }
    if (merged == ToolRuntimeSetting.DEFAULT) return copy(workspaceIdForArguments = resolveId)
    val anyReturnOverride = targets.enabled.any { it.runtimeFor(toolName).returnDetails != null }
    return copy(
        workspaceIdForArguments = resolveId,
        returnDetailsForArguments = { args -> returnDetailsFor(targets, toolName, args) },
        hasReturnDetailsOverride = anyReturnOverride,
        minRoundsForArguments = { args -> minRoundsFor(targets, toolName, args) },
    )
}

/** 按这次调用实际落到的工作区取回传设置；解析失败时按默认完整回传处理。 */
private fun returnDetailsFor(targets: WorkspaceToolTargets, toolName: String, args: JsonElement): Boolean? {
    val params = args as? JsonObject ?: return null
    val target = runCatching { targets.resolve(params) }.getOrNull() ?: return null
    return target.runtimeFor(toolName).returnDetails
}

/** 同上，取限流间隔；解析失败时按不限流处理，避免因为参数写错就把工具锁死。 */
private fun minRoundsFor(targets: WorkspaceToolTargets, toolName: String, args: JsonElement): Int {
    val params = args as? JsonObject ?: return ToolRuntimeSetting.MIN_ROUNDS
    val target = runCatching { targets.resolve(params) }.getOrNull() ?: return ToolRuntimeSetting.MIN_ROUNDS
    return target.runtimeFor(toolName).minRounds
}

/**
 * 单个工作区上某个工具的设置；没配过时回落到 shell 的父设置。
 *
 * `workspace_shell_output` / `workspace_shell_kill` 与 `workspace_shell` 是同一件事的三个入口，
 * 界面上只列 shell 一项，所以它们跟着 shell 的设置走。
 */
internal fun WorkspaceTarget.runtimeFor(toolName: String): ToolRuntimeSetting {
    val own = toolRuntime.runtimeSetting(toolName)
    if (!own.isDefault || toolName !in SHELL_CHILD_TOOL_NAMES) return own
    return toolRuntime.runtimeSetting(WORKSPACE_SHELL_TOOL_NAME)
}

/** 与 shell 共用一个设置项的从属工具。 */
private val SHELL_CHILD_TOOL_NAMES = setOf("workspace_shell_output", "workspace_shell_kill")

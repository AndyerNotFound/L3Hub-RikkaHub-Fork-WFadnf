package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.mergedForSharedTool
import me.rerere.rikkahub.service.BackgroundShellTask
import kotlin.uuid.Uuid

internal fun Tool.withBackgroundShellRuntime(background: BackgroundShell): Tool = withBackgroundShellRuntime(
    targets = background.targets,
    conversationId = background.conversationId,
    taskById = { background.manager.tasks.value[it] },
)

/**
 * Background output/kill calls have a task ID, not a workspace selector. The live task determines
 * argument-time settings; saved result metadata determines projection-time settings. The default
 * workspace is never consulted, including when a task has expired or its ID has been reused.
 *
 * Task lookup is injectable so ownership and projection can be tested without starting a shell.
 * Access checks remain in BackgroundShell.requireTaskAccess and BackgroundShellManager.
 */
internal fun Tool.withBackgroundShellRuntime(
    targets: List<WorkspaceTarget>,
    conversationId: Uuid,
    taskById: (String) -> BackgroundShellTask?,
): Tool {
    val toolName = name
    val enabled = targets.filter { it.supportsBackgroundShell && it.allowsTool(WORKSPACE_SHELL_TOOL_NAME) }
    val merged = enabled.map { it.runtimeFor(toolName) }.mergedForSharedTool()

    fun taskTarget(args: JsonElement): WorkspaceTarget? {
        val id = args.backgroundTaskId() ?: return null
        val task = taskById(id)?.takeIf { it.id == id && it.conversationId == conversationId } ?: return null
        return enabled.firstOrNull { it.id == task.workspaceId }
    }

    fun resultTarget(args: JsonElement, output: List<UIMessagePart>): WorkspaceTarget? {
        val id = args.backgroundTaskId() ?: return null
        val workspaceId = output.backgroundTaskWorkspaceId(conversationId, id) ?: return null
        return enabled.firstOrNull { it.id == workspaceId }
    }

    // A valid target's null setting keeps normal defaults. Unknown ownership is receipt-only,
    // including legacy results without metadata: never reinterpret their IDs against today's task map.
    fun returnDetails(target: WorkspaceTarget?): Boolean? =
        if (target == null) false else target.runtimeFor(toolName).returnDetails

    return copy(
        hasReturnDetailsOverride = true,
        returnDetailsForArguments = { args -> returnDetails(taskTarget(args)) },
        returnDetailsForResult = { args, output -> returnDetails(resultTarget(args, output)) },
        resultSelectorModes = merged.resultModes,
        minRoundsForArguments = { args -> taskTarget(args)?.runtimeFor(toolName)?.minRounds ?: ToolRuntimeSetting.MIN_ROUNDS },
    )
}

private fun JsonElement.backgroundTaskId(): String? =
    ((this as? JsonObject)?.get("task_id") as? JsonPrimitive)
        ?.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)

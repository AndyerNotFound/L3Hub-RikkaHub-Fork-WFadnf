package me.rerere.rikkahub.data.ai.subagent

import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ExecutionPermission

/** Apply both profiles before building tools; a name match alone does not confine workspace selection. */
internal fun delegatedCapabilities(parent: Assistant, target: Assistant): Assistant {
    val workspaces = target.allWorkspaceIds.intersect(parent.allWorkspaceIds)
    return target.copy(
        executionPermission = when {
            parent.executionPermission == ExecutionPermission.READ_ONLY || target.executionPermission == ExecutionPermission.READ_ONLY -> ExecutionPermission.READ_ONLY
            parent.executionPermission == ExecutionPermission.APPROVAL || target.executionPermission == ExecutionPermission.APPROVAL -> ExecutionPermission.APPROVAL
            else -> ExecutionPermission.FULL
        },
        localTools = target.localTools.intersect(parent.localTools.toSet()).toList(),
        workspaceId = target.primaryWorkspaceId?.takeIf { it in workspaces } ?: workspaces.firstOrNull(),
        workspaceIds = workspaces,
        mcpServers = target.mcpServers.intersect(parent.mcpServers),
        enabledSkills = target.enabledSkills.intersect(parent.enabledSkills),
        enableWebSearch = target.enableWebSearch && parent.enableWebSearch,
        // Memory and chat-history tools are scoped to a profile. A child cannot gain a new private store.
        enableMemory = target.enableMemory && parent.enableMemory && target.useGlobalMemory && parent.useGlobalMemory,
        enableMemoryWrite = target.enableMemoryWrite && parent.enableMemoryWrite,
        enableRecentChatsReference = false,
        allowedSubAgentIds = target.allowedSubAgentIds.intersect(parent.allowedSubAgentIds),
    )
}

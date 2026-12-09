package me.rerere.rikkahub.data.ai.subagent

import me.rerere.rikkahub.data.model.Assistant

const val SUB_AGENT_STATE_RUNNING = "running"
const val SUB_AGENT_STATE_QUEUED = "queued"
const val SUB_AGENT_STATE_WAITING = "waiting"
const val SUB_AGENT_STATE_COMPLETED = "completed"
const val SUB_AGENT_STATE_FAILED = "failed"

// wait=true 时最多让父回合等多久；超时后按后台任务处理，结果照常投递
const val DEFAULT_SUB_AGENT_WAIT_SECONDS = 600
internal const val MIN_WAIT_TIMEOUT_SECONDS = 30
internal const val MAX_WAIT_TIMEOUT_SECONDS = 1800

/** 子代理的显示名：名字没填时用 id，回复里不会出现一对空引号 */
internal fun subAgentLabel(assistant: Assistant): String =
    assistant.name.ifBlank { assistant.id.toString() }

/**
 * 派发目标匹配：助手名（忽略大小写）或 id。
 *
 * 工具层先用它筛一遍，runner 再用它做最终解析。两边规则必须一致，
 * 否则会出现「工具说没有这个子代理，runner 其实能匹配上」这种自相矛盾的回复。
 */
internal fun Assistant.matchesSubAgentName(target: String): Boolean {
    val name = target.trim()
    if (name.isEmpty()) return false
    return this.name.equals(name, ignoreCase = true) || id.toString().equals(name, ignoreCase = true)
}

internal fun subAgentDispatchState(
    activeCount: Int,
    maxParallel: Int,
    hasQueuedTasks: Boolean = false,
): String = if (activeCount < maxParallel && !hasQueuedTasks) {
    SUB_AGENT_STATE_RUNNING
} else {
    SUB_AGENT_STATE_QUEUED
}

internal fun subAgentCanDispatchAtDepth(depth: Int, maxDepth: Int): Boolean = depth < maxDepth

internal fun String?.isSubAgentInProgress(): Boolean =
    this == SUB_AGENT_STATE_RUNNING || this == SUB_AGENT_STATE_QUEUED || this == SUB_AGENT_STATE_WAITING

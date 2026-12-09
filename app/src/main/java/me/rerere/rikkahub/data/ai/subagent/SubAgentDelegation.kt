package me.rerere.rikkahub.data.ai.subagent

import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.model.Assistant
import kotlin.uuid.Uuid

/**
 * 子会话的能力快照，存在既有的会话配置列里，不涉及数据库迁移。
 *
 * 桥接时代它同时记着进程里的身份（rootId / uid / parentUid）；内核回到 Kotlin 之后
 * 那几个字段没有读者了，但**不能删**——老会话的那一份还带着它们，删字段等于让整份配置
 * 解不出来。新写入的快照把身份留空，只留 [capabilitySnapshot] 与 [allowedTools]。
 */
@Serializable
data class SubAgentDelegation(
    val rootId: Uuid,
    val uid: String,
    val parentUid: String,
    val allowedTools: Set<String>,
    val capabilitySnapshot: Assistant,
    val allowBuiltInSearch: Boolean = false,
)

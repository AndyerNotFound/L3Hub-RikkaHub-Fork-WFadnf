package me.rerere.rikkahub.data.ai

import me.rerere.ai.agent.ToolOutbox
import me.rerere.rikkahub.data.datastore.SettingsStore

/**
 * 全 APP 共用的工具调度入口。
 *
 * 工具发件箱的并行上限直接读最新设置，改动当轮生效，不用重启。
 */
class AgentScheduler(
    private val settingsStore: SettingsStore,
) {
    val toolOutbox = ToolOutbox(
        maxParallel = { settingsStore.settingsFlow.value.toolMaxParallel.coerceIn(1, 12) },
    )

    /** 工具发件箱里正在跑 / 还在排队的数量，界面显示用 */
    val runningTools: Int get() = toolOutbox.runningCount

    val queuedTools: Int get() = toolOutbox.queuedCount
}

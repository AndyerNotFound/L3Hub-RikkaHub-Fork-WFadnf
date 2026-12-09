package me.rerere.rikkahub.data.ai

import me.rerere.ai.agent.StepGate
import me.rerere.ai.agent.ToolOutbox
import me.rerere.rikkahub.data.datastore.SettingsStore

/**
 * 全 APP 共用的调度入口：工具发件箱与模型请求闸门。
 *
 * 两个上限都直接读最新的设置，改滑块当轮生效，不用重启：
 * - 工具发件箱：所有会话、所有子代理的工具调用共用一个上限（1..12）
 * - 请求闸门：所有代理的模型请求共用一个上限（1..4）
 *
 * 会话属于哪条通道由调用方给出（[me.rerere.ai.agent.AgentLane.PRIMARY] 用户会话、
 * [me.rerere.ai.agent.AgentLane.CHILD] 子代理），两条通道共用上限，只是让子代理的排队能被单独看到。
 */
class AgentScheduler(
    private val settingsStore: SettingsStore,
) {
    val toolOutbox = ToolOutbox(
        maxParallel = { settingsStore.settingsFlow.value.toolMaxParallel.coerceIn(1, 12) },
    )

    val stepGate = StepGate(
        maxPermits = { settingsStore.settingsFlow.value.subAgentMaxParallel.coerceIn(1, 4) },
    )

    /** 工具发件箱里正在跑 / 还在排队的数量，界面显示用 */
    val runningTools: Int get() = toolOutbox.runningCount

    val queuedTools: Int get() = toolOutbox.queuedCount

    /** 正在请求模型的代理数 / 排队数 */
    val runningAgents: Int get() = stepGate.activeCount

    val queuedAgents: Int get() = stepGate.queuedCount
}

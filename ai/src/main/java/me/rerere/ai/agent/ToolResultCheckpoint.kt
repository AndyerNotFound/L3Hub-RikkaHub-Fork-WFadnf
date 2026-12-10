package me.rerere.ai.agent

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/**
 * 单一结果收集器写入、宿主在运行结束后读取的检查点。
 *
 * 不用 Flow 事件传递：取消会丢弃 flowOn 尚未交付的帧。宿主应在 agent 的子协程全部结束后合并，
 * 再执行自己的持久化。它不提供进程崩溃与外部副作用之间的事务或 exactly-once 保证。
 */
class ToolResultCheckpoint {
    @Volatile
    var message: UIMessage? = null
        private set

    internal fun record(completed: UIMessage) {
        message = completed
    }

    /** 保留已经收到的续写，只补回尚未交付的完成结果；按本地 part 位置定位，不按外部 ID 全局替换。 */
    fun recover(latest: UIMessage?): UIMessage? {
        val completed = message ?: return latest
        if (latest == null) return completed
        if (latest.id != completed.id) return latest
        if (latest.parts.size < completed.parts.size) return completed
        return latest.copy(
            parts = latest.parts.mapIndexed { index, part ->
                val saved = completed.parts.getOrNull(index) as? UIMessagePart.Tool
                if (saved?.isExecuted == true && part is UIMessagePart.Tool &&
                    part.toolCallId == saved.toolCallId && !part.isExecuted
                ) {
                    saved
                } else {
                    part
                }
            }
        )
    }
}

package me.rerere.rikkahub.service

import kotlinx.coroutines.CancellationException
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.getStoredAssistantOf
import kotlin.uuid.Uuid

private const val LIVE_UPDATE_INTERVAL_MS = 1_000L

/**
 * 通知资格与查询节流，和 Android 通知绘制分开。由通知事件的单个 collector 串行调用。
 * [loadSummary] 只读会话元数据，不能为查询助手的一个开关而反序列化整段消息。
 */
internal class ChatNotificationPolicy(
    private val settings: () -> Settings,
    private val loadSummary: suspend (Uuid) -> Conversation?,
    private val clock: () -> Long,
) {
    private val lastCheckedAt = mutableMapOf<Uuid, Long>()

    suspend fun allowsLiveUpdate(
        conversationId: Uuid,
        foreground: Boolean,
        statusChange: Boolean = false,
    ): Boolean {
        val current = settings()
        val display = current.displaySetting
        if (foreground || !display.enableNotificationOnMessageGeneration || !display.enableLiveUpdateNotification) {
            return false
        }
        val now = clock()
        val previous = lastCheckedAt[conversationId]
        // 压缩开始/结束是离散事件，不能因为刚发过正文进度就丢掉状态变化。
        if (!statusChange && previous != null && now - previous < LIVE_UPDATE_INTERVAL_MS) return false
        // 拒发、查询失败也占用窗口：否则关闭通知的助手反而会逐 chunk 查库。
        lastCheckedAt[conversationId] = now
        return assistantAllowsNotifications(conversationId, current)
    }

    suspend fun allowsCompletion(conversationId: Uuid, foreground: Boolean): Boolean {
        val current = settings()
        if (foreground || !current.displaySetting.enableNotificationOnMessageGeneration) return false
        return assistantAllowsNotifications(conversationId, current)
    }

    fun clear(conversationId: Uuid) {
        lastCheckedAt.remove(conversationId)
    }

    private suspend fun assistantAllowsNotifications(conversationId: Uuid, current: Settings): Boolean = try {
        val conversation = loadSummary(conversationId)
        conversation == null || current.getStoredAssistantOf(conversation).enableNotification
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // 保留原行为：临时读取失败不阻止本次通知，但仍由窗口限制重查次数。
        true
    }
}

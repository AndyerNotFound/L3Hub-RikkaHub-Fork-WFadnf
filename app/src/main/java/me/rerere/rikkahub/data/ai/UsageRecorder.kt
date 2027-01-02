package me.rerere.rikkahub.data.ai

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.merge
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.ImageEditParams
import me.rerere.ai.provider.ImageGenerationParams
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.ImageGenerationItem
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.db.dao.UsageRecordDAO
import me.rerere.rikkahub.data.db.entity.UsageRecordEntity
import kotlin.uuid.Uuid

private const val TAG = "UsageRecorder"

/** 用量从哪类请求来，按名称存进 usage_record.source */
enum class UsageSource {
    CHAT,
    COMPRESSION,
    TITLE,
    SUGGESTION,
    TRANSLATION,
    MEMORY,
    OCR,
    TOOL_APPROVAL,
}

/** 记录用量时附带的归属信息 */
data class UsageTag(
    val source: UsageSource,
    val assistantId: Uuid? = null,
    val conversationId: Uuid? = null,
)

/**
 * 把每次模型请求的 usage 写进 usage_record。
 *
 * 发起请求的地方用 [wrap] 包一层 provider，每次 generateText / streamText 结束时记一行；
 * 重试的每次尝试都是独立的请求，各记各的。写库在 [scope] 里异步进行，失败只打日志，不影响请求本身。
 */
class UsageRecorder(
    private val dao: UsageRecordDAO,
    private val scope: CoroutineScope,
    private val gate: ProviderGate,
) {
    fun <T : ProviderSetting> wrap(provider: Provider<T>, tag: UsageTag): Provider<T> =
        UsageRecordingProvider(provider, tag)

    private fun record(
        tag: UsageTag,
        providerSetting: ProviderSetting,
        params: TextGenerationParams,
        usage: TokenUsage,
        cost: Double,
    ) {
        if (usage.promptTokens <= 0 && usage.completionTokens <= 0) return
        val record = UsageRecordEntity(
            createdAt = System.currentTimeMillis(),
            source = tag.source.name,
            providerId = providerSetting.id.toString(),
            modelId = params.model.id.toString(),
            modelName = params.model.modelId,
            assistantId = tag.assistantId?.toString(),
            conversationId = tag.conversationId?.toString(),
            promptTokens = usage.promptTokens,
            completionTokens = usage.completionTokens,
            cachedTokens = usage.cachedTokens,
            cost = cost,
        )
        // Room 的 suspend 写入自己会切到后台线程
        scope.launch {
            runCatching { dao.insert(record) }
                .onFailure { Log.w(TAG, "Failed to record usage", it) }
        }
    }

    private inner class UsageRecordingProvider<T : ProviderSetting>(
        private val delegate: Provider<T>,
        private val tag: UsageTag,
    ) : Provider<T> by delegate {
        override suspend fun generateText(
            providerSetting: T,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult {
            // 先过提供商自己的频率 / 时间窗 / 锁定检查，再真正发请求
            val ticket = gate.begin(providerSetting, messages, params)
            var usage: TokenUsage? = null
            // 拿到结果才算成交；抛异常的那次整条撤掉，别让预估 token 留在账本里锁死渠道。
            // 上游其实扣了费的那一次会体现在下一次的真实 usage 上，本地窗口少算一次
            // 总比断网重试几次就误锁渠道要好。
            var settled = false
            try {
                val result = delegate.generateText(providerSetting, messages, params)
                usage = result.usage
                settled = true
                return result
            } finally {
                if (settled) {
                    // 先让 gate 按真实 usage 结算费用，再把费用和 token 一起写进流水
                    val cost = gate.finish(ticket, usage)
                    usage?.let { record(tag, providerSetting, params, it, cost?.total ?: 0.0) }
                } else {
                    gate.release(ticket)
                }
            }
        }

        override suspend fun streamText(
            providerSetting: T,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> = flow {
            val ticket = gate.begin(providerSetting, messages, params)
            // 同一次请求里的 usage 是逐步更新的快照，按 merge 合并；中途取消或出错时已经产生的用量也要记下
            var usage: TokenUsage? = null
            // 已经吐过内容就说明这次请求确实到了上游：之后出错也要按一次请求结算，
            // 一个 chunk 都没吐就结束（含同步抛异常与上游直接空流）则整条撤掉
            var settled = false
            try {
                // 取 Flow 本身也是 suspend 的，鉴权失败、地址拼错这类异常在这里就抛出来；
                // 放在 try 外面的话 finally 不会执行，占位会一直留到窗口滑出去为止
                val upstream = delegate.streamText(providerSetting, messages, params)
                upstream.collect { chunk ->
                    settled = true
                    if (chunk is StreamChunk.Usage) usage = usage.merge(chunk.usage)
                    emit(chunk)
                }
            } finally {
                if (settled) {
                    val cost = gate.finish(ticket, usage)
                    usage?.let { record(tag, providerSetting, params, it, cost?.total ?: 0.0) }
                } else {
                    gate.release(ticket)
                }
            }
        }

        /**
         * 生图与改图：先过定时锁再发。
         *
         * 这两条路径原来直接透传 delegate，既不过 [ProviderGate] 也不查锁——用户配了「夜间
         * 不请求」，生图在锁定期内照样发出去扣费。这里只补锁检查：生图没有 token 用量，
         * 按费用或请求数计窗需要先定口径，不在这一处顺手决定。
         */
        override suspend fun generateImage(
            providerSetting: ProviderSetting,
            params: ImageGenerationParams,
        ): Flow<ImageGenerationItem> {
            gate.requireUnlocked(providerSetting)
            return delegate.generateImage(providerSetting, params)
        }

        override suspend fun editImage(
            providerSetting: ProviderSetting,
            params: ImageEditParams,
        ): Flow<ImageGenerationItem> {
            gate.requireUnlocked(providerSetting)
            return delegate.editImage(providerSetting, params)
        }
    }
}

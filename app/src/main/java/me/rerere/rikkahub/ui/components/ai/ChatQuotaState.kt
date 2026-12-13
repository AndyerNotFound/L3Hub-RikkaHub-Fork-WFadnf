package me.rerere.rikkahub.ui.components.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import me.rerere.ai.provider.ProviderGuard
import me.rerere.ai.provider.ProviderLockState
import me.rerere.ai.provider.ProviderQuota
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.supportsQuota
import me.rerere.rikkahub.data.ai.ProviderGate
import me.rerere.rikkahub.data.ai.ProviderGateStatus
import org.koin.compose.koinInject

private const val STATUS_REFRESH_MILLIS = 5_000L
private const val QUOTA_PREVIEW_MILLIS = 3_000L

internal val ProviderSetting.hasChatQuota: Boolean
    get() = supportsQuota || guard.hasRateLimit || guard.locks.any { it.enabled }

internal data class ChatQuotaStripData(
    val status: ProviderGateStatus? = null,
    val lockState: ProviderLockState? = null,
    val quota: Result<ProviderQuota>? = null,
    // 余额没变也算一次刷新，不能只用 quota 当计时器的键。
    val quotaRefreshId: Int = 0,
)

// Gate 会统计所有用量，没启用的指标变化不该唤醒看板。
internal fun ProviderGateStatus.forChatQuota(guard: ProviderGuard) = copy(
    rpmUsed = if (guard.rpmLimit > 0) rpmUsed else 0,
    tpmUsed = if (guard.tpmLimit > 0) tpmUsed else 0,
    windows = windows.filter { it.window.isEnabled },
)

/** 轮询跟随渠道而非卡片的可见性，摘要和展开区共用一份数据。 */
@Composable
internal fun rememberChatQuotaStripData(provider: ProviderSetting): ChatQuotaStripData {
    val guard = provider.guard
    val hasLocks = guard.locks.any { it.enabled }
    var status by remember(guard) { mutableStateOf<ProviderGateStatus?>(null) }
    var lockState by remember(guard.locks) { mutableStateOf<ProviderLockState?>(null) }
    if (guard.hasRateLimit || hasLocks) {
        val gate = koinInject<ProviderGate>()
        LaunchedEffect(guard) {
            while (true) {
                if (hasLocks) lockState = gate.lockState(provider)
                if (guard.hasRateLimit) {
                    val result = runCatching { gate.status(provider) }
                    ensureActive()
                    result.onSuccess { status = it.forChatQuota(guard) }
                }
                delay(STATUS_REFRESH_MILLIS)
            }
        }
    }
    var quotaRefreshId by remember { mutableIntStateOf(0) }
    val quota = if (provider.supportsQuota) {
        rememberProviderQuota(
            providerSetting = provider,
            refreshIntervalMillis = guard.quotaRefreshSeconds * 1_000L,
            onRefreshed = { quotaRefreshId++ },
        )
    } else {
        null
    }
    return ChatQuotaStripData(status, lockState, quota, quotaRefreshId)
}

@Composable
internal fun rememberChatQuotaVisible(data: ChatQuotaStripData, expanded: Boolean): Boolean {
    var visible by remember { mutableStateOf(expanded) }
    // 本地状态按值去重，渠道额度按刷新次数计。展开取消倒计时，收起重新给足 3 秒。
    LaunchedEffect(data.status, data.lockState, data.quotaRefreshId, expanded) {
        val refreshed = data.status != null || data.lockState != null || data.quotaRefreshId != 0
        if (expanded || refreshed) visible = true
        if (visible && !expanded) {
            delay(QUOTA_PREVIEW_MILLIS)
            visible = false
        }
    }
    return expanded || visible
}

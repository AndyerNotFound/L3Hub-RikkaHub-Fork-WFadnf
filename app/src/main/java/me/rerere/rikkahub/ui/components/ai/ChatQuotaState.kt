package me.rerere.rikkahub.ui.components.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import me.rerere.rikkahub.ui.hooks.VisibleLaunchedEffect
import org.koin.compose.koinInject

private const val STATUS_REFRESH_MILLIS = 5_000L

internal val ProviderSetting.hasChatQuota: Boolean
    get() = supportsQuota || guard.hasRateLimit || guard.locks.any { it.enabled }

internal data class ChatQuotaStripData(
    val status: ProviderGateStatus? = null,
    val lockState: ProviderLockState? = null,
    val quota: Result<ProviderQuota>? = null,
)

// Gate 会统计所有用量，没启用的指标变化不应触发重组。
internal fun ProviderGateStatus.forChatQuota(guard: ProviderGuard) = copy(
    rpmUsed = if (guard.rpmLimit > 0) rpmUsed else 0,
    tpmUsed = if (guard.tpmLimit > 0) tpmUsed else 0,
    windows = windows.filter { it.window.isEnabled },
)

/** 可见时轮询，摘要和展开区共用一份数据，折叠不重新查询。 */
@Composable
internal fun rememberChatQuotaStripData(provider: ProviderSetting, enabled: Boolean): ChatQuotaStripData {
    val guard = provider.guard
    val hasLocks = guard.locks.any { it.enabled }
    var status by remember(guard) { mutableStateOf<ProviderGateStatus?>(null) }
    var lockState by remember(guard.locks) { mutableStateOf<ProviderLockState?>(null) }
    if (guard.hasRateLimit || hasLocks) {
        val gate = koinInject<ProviderGate>()
        VisibleLaunchedEffect(provider.id, guard, enabled = enabled) {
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
    val quota = if (provider.supportsQuota) {
        rememberProviderQuota(
            providerSetting = provider,
            enabled = enabled,
            refreshIntervalMillis = guard.quotaRefreshSeconds * 1_000L,
        )
    } else {
        null
    }
    return ChatQuotaStripData(status, lockState, quota)
}

package me.rerere.rikkahub.ui.pages.setting.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.ai.provider.ProviderGuard
import me.rerere.ai.provider.ProviderLockRepeat
import me.rerere.ai.provider.ProviderLockSchedule
import me.rerere.ai.provider.ProviderQuotaMetric
import me.rerere.ai.provider.ProviderQuotaWindow
import me.rerere.ai.provider.ProviderQuotaWindowMode
import me.rerere.ai.provider.ProviderQuotaWindowUnit
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.RequestOverride
import me.rerere.ai.provider.validate
import me.rerere.ai.provider.variableHint
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ProviderGate
import me.rerere.rikkahub.data.ai.ProviderGateStatus
import me.rerere.rikkahub.data.ai.ProviderWindowUsage
import me.rerere.rikkahub.data.ai.formatGuardDuration
import me.rerere.rikkahub.data.ai.formatGuardTime
import me.rerere.rikkahub.data.ai.label
import me.rerere.rikkahub.ui.components.ui.AppSwitch
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.WeekdayPickerDialog
import me.rerere.rikkahub.ui.components.ui.glassSegmentedButtonColors
import me.rerere.rikkahub.ui.components.ui.weekdayListLabel
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapseWhen
import me.rerere.rikkahub.ui.style.Switch
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.JetbrainsMono
import me.rerere.rikkahub.utils.formatCost
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.components.rememberDialogDismiss
import org.koin.compose.koinInject

private val LOCK_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val COST_INPUT_REGEX = Regex("""^\d{0,9}(\.\d{0,6})?$""")
private val LOCK_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
private val LOCK_DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 提供商高级设置里的请求调度：频率限制、自定义时间段限额、自动锁定、余额刷新和 cURL 覆写。
 *
 * 所有改动都通过 [ProviderSetting.copyProvider] 写回 [ProviderGuard]，随提供商一起保存和分享。
 */
@Composable
fun ProviderGuardSettings(
    provider: ProviderSetting,
    onEdit: (ProviderSetting) -> Unit,
) {
    val guard = provider.guard
    val gate = koinInject<ProviderGate>()
    val showQuotaRefresh = provider is ProviderSetting.ApiKey || provider is ProviderSetting.Account

    fun update(newGuard: ProviderGuard) {
        onEdit(provider.copyProvider(guard = newGuard))
    }

    var tick by remember(provider.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(provider.id) {
        while (true) {
            delay(5_000)
            tick = System.currentTimeMillis()
        }
    }
    var status by remember(provider.id) { mutableStateOf<ProviderGateStatus?>(null) }
    val statusTick = tick / 10_000
    LaunchedEffect(provider.id, guard.rpmLimit, guard.tpmLimit, guard.windows, guard.locks, statusTick) {
        status = runCatching { gate.status(provider) }.getOrNull()
    }
    val lockState = remember(guard.locks, tick / 5_000) {
        gate.lockState(provider, Instant.fromEpochMilliseconds(tick))
    }

    var editingWindow by remember { mutableStateOf<ProviderQuotaWindow?>(null) }
    var showWindowSheet by remember { mutableStateOf(false) }
    var editingLock by remember { mutableStateOf<ProviderLockSchedule?>(null) }
    var showLockSheet by remember { mutableStateOf(false) }
    // 每次打开抽屉递增一次：只重开同一个计划时也能丢弃上次取消前未保存的草稿，同时保留退场动画
    var lockSheetSession by remember { mutableLongStateOf(0L) }

    ProviderGateStatusCard(
        status = status,
        lockedUntil = lockState.lockedUntil,
        nextLockAt = lockState.nextStart,
    )

    ProviderRateLimitCard(
        guard = guard,
        status = status,
        onGuardChange = ::update,
        onAddWindow = {
            editingWindow = null
            showWindowSheet = true
        },
        onEditWindow = { window ->
            editingWindow = window
            showWindowSheet = true
        },
    )

    ProviderLockCard(
        guard = guard,
        onGuardChange = ::update,
        onAddLock = {
            editingLock = null
            lockSheetSession += 1
            showLockSheet = true
        },
        onEditLock = { lock ->
            editingLock = lock
            lockSheetSession += 1
            showLockSheet = true
        },
    )

    MotionExpandCollapseWhen(visible = showQuotaRefresh) {
        ProviderQuotaRefreshCard(
            guard = guard,
            onGuardChange = ::update,
        )
    }

    if (provider is ProviderSetting.ApiKey) {
        ProviderRequestOverrideCard(
            guard = guard,
            providerId = provider.id.toString(),
            onGuardChange = ::update,
        )
    }

    QuotaWindowSheet(
        visible = showWindowSheet,
        initial = editingWindow,
        onDismiss = { showWindowSheet = false },
        onConfirm = { window ->
            val exists = guard.windows.any { it.id == window.id }
            update(
                guard.copy(
                    windows = if (exists) {
                        guard.windows.map { if (it.id == window.id) window else it }
                    } else {
                        guard.windows + window
                    }
                )
            )
            showWindowSheet = false
        },
    )

    key(lockSheetSession) {
        LockScheduleSheet(
            visible = showLockSheet,
            initial = editingLock,
            onDismiss = { showLockSheet = false },
            onConfirm = { lock ->
                val exists = guard.locks.any { it.id == lock.id }
                update(
                    guard.copy(
                        locks = if (exists) {
                            guard.locks.map { if (it.id == lock.id) lock else it }
                        } else {
                            guard.locks + lock
                        }
                    )
                )
                showLockSheet = false
            },
        )
    }
}

@Composable
private fun ProviderGateStatusCard(
    status: ProviderGateStatus?,
    lockedUntil: Instant?,
    nextLockAt: Instant?,
) {
    val context = LocalContext.current
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    CardGroup {
        item(
            headlineContent = { Text(stringResource(R.string.setting_provider_guard_status)) },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val minuteText = if (status != null) {
                        stringResource(
                            R.string.setting_provider_guard_status_minute,
                            status.rpmUsed,
                            status.tpmUsed.formatNumber(binaryUnits),
                        )
                    } else {
                        "…"
                    }
                    Text(
                        text = minuteText,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = when {
                            lockedUntil != null -> stringResource(
                                R.string.setting_provider_guard_lock_current,
                                formatGuardTime(context, lockedUntil),
                            )
                            nextLockAt != null -> stringResource(
                                R.string.setting_provider_guard_lock_next,
                                formatGuardTime(context, nextLockAt),
                            )
                            else -> stringResource(R.string.setting_provider_guard_lock_none)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lockedUntil != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            },
        )
    }
}

@Composable
private fun ProviderRateLimitCard(
    guard: ProviderGuard,
    status: ProviderGateStatus?,
    onGuardChange: (ProviderGuard) -> Unit,
    onAddWindow: () -> Unit,
    onEditWindow: (ProviderQuotaWindow) -> Unit,
) {
    CardGroup {
        formItem(
            headlineContent = { Text(stringResource(R.string.setting_provider_guard_rate_section)) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RateField(
                    label = stringResource(R.string.setting_provider_guard_rpm),
                    value = guard.rpmLimit,
                    onValueChange = { onGuardChange(guard.copy(rpmLimit = it)) },
                )
                Text(
                    text = stringResource(R.string.setting_provider_guard_rpm_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(6.dp))
                RateField(
                    label = stringResource(R.string.setting_provider_guard_tpm),
                    value = guard.tpmLimit,
                    onValueChange = { onGuardChange(guard.copy(tpmLimit = it)) },
                )
                Text(
                    text = stringResource(R.string.setting_provider_guard_tpm_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        formItem(
            headlineContent = { Text(stringResource(R.string.setting_provider_guard_windows)) },
            supportingContent = { Text(stringResource(R.string.setting_provider_guard_windows_desc)) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (guard.windows.isEmpty()) {
                    Text(
                        text = stringResource(R.string.setting_provider_guard_window_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                guard.windows.forEach { window ->
                    WindowRow(
                        window = window,
                        usage = status?.windows?.firstOrNull { it.window.id == window.id },
                        onClick = { onEditWindow(window) },
                        onDelete = {
                            onGuardChange(guard.copy(windows = guard.windows.filterNot { it.id == window.id }))
                        },
                    )
                }
                TextButton(onClick = onAddWindow) {
                    Icon(HugeIcons.Add01, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.setting_provider_guard_window_add))
                }
            }
        }
    }
}

@Composable
private fun RateField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        NumberField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.width(110.dp),
        )
    }
}

@Composable
private fun WindowRow(
    window: ProviderQuotaWindow,
    usage: ProviderWindowUsage?,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val isCost = window.metric == ProviderQuotaMetric.COST
    val metric = stringResource(
        when (window.metric) {
            ProviderQuotaMetric.REQUESTS -> R.string.setting_provider_guard_metric_requests
            ProviderQuotaMetric.TOKENS -> R.string.setting_provider_guard_metric_tokens
            ProviderQuotaMetric.COST -> R.string.setting_provider_guard_window_cost_limit
        }
    )
    val limitText = if (isCost) {
        window.costLimit.formatCost()
    } else {
        window.limit.formatNumber(binaryUnits)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(
                    R.string.setting_provider_guard_window_summary,
                    window.label(context),
                    metric,
                    limitText,
                ),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (window.mode != ProviderQuotaWindowMode.ROLLING) {
                Text(
                    text = windowStartLabel(window),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (window.isEnabled && usage != null) {
                val full = if (isCost) {
                    usage.costUsed >= window.costLimit
                } else {
                    usage.used >= window.limit
                }
                val usedText = if (isCost) {
                    stringResource(
                        R.string.setting_provider_guard_used,
                        usage.costUsed.formatCost(),
                        window.costLimit.formatCost(),
                    )
                } else {
                    stringResource(
                        R.string.setting_provider_guard_used,
                        usage.used.formatNumber(binaryUnits),
                        window.limit.formatNumber(binaryUnits),
                    )
                }
                val resetText = if (usage.resetAt != null) {
                    " · " + stringResource(
                        R.string.setting_provider_guard_reset_at,
                        formatGuardTime(context, usage.resetAt),
                    )
                } else {
                    ""
                }
                Text(
                    text = usedText + resetText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (!window.isEnabled) {
                Text(
                    text = stringResource(R.string.setting_provider_guard_window_disabled),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = HugeIcons.Delete01,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun windowStartLabel(window: ProviderQuotaWindow): String {
    val context = LocalContext.current
    if (window.mode == ProviderQuotaWindowMode.FIRST_REQUEST) {
        if (window.effectiveAt <= 0) {
            return stringResource(R.string.setting_provider_guard_window_effective_unset)
        }
        return stringResource(
            R.string.setting_provider_guard_window_effective_at,
            formatGuardTime(context, Instant.fromEpochMilliseconds(window.effectiveAt)),
        )
    }
    val start = runCatching {
        LocalDateTime.of(LocalDate.parse(window.anchorDate), LocalTime.parse(window.anchorTime))
    }.getOrNull() ?: return stringResource(R.string.setting_provider_guard_window_anchor_natural)
    return stringResource(
        R.string.setting_provider_guard_window_anchor_prefix,
        start.format(LOCK_DATE_TIME_FORMAT),
    )
}

@Composable
private fun ProviderLockCard(
    guard: ProviderGuard,
    onGuardChange: (ProviderGuard) -> Unit,
    onAddLock: () -> Unit,
    onEditLock: (ProviderLockSchedule) -> Unit,
) {
    CardGroup {
        item(
            headlineContent = { Text(stringResource(R.string.setting_provider_guard_locks)) },
            supportingContent = { Text(stringResource(R.string.setting_provider_guard_locks_desc)) },
        )
        if (guard.locks.isEmpty()) {
            item(
                headlineContent = {
                    Text(
                        text = stringResource(R.string.setting_provider_guard_lock_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
        guard.locks.forEach { lock ->
            item(
                onClick = { onEditLock(lock) },
                headlineContent = { Text(lockSummary(lock)) },
                supportingContent = { Text(lockSupportingText(lock)) },
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Switch(
                            checked = lock.enabled,
                            onCheckedChange = { enabled ->
                                onGuardChange(
                                    guard.copy(
                                        locks = guard.locks.map {
                                            if (it.id == lock.id) it.copy(enabled = enabled) else it
                                        }
                                    )
                                )
                            },
                        )
                        IconButton(
                            onClick = {
                                onGuardChange(guard.copy(locks = guard.locks.filterNot { it.id == lock.id }))
                            }
                        ) {
                            Icon(
                                imageVector = HugeIcons.Delete01,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        }
        item(
            onClick = onAddLock,
            headlineContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(HugeIcons.Add01, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.setting_provider_guard_lock_add))
                }
            },
        )
    }
}

@Composable
private fun lockSummary(lock: ProviderLockSchedule): String {
    val context = LocalContext.current
    val start = lock.parsedStart() ?: return "—"
    val duration = formatGuardDuration(context, lock.durationMinutes)
    return when (lock.repeat) {
        ProviderLockRepeat.DAILY -> stringResource(
            R.string.setting_provider_guard_lock_summary_daily,
            start.format(LOCK_TIME_FORMAT),
            duration,
        )

        ProviderLockRepeat.WEEKLY -> stringResource(
            R.string.setting_provider_guard_lock_summary_weekly,
            weekdayListLabel(lock.weekdays(start.toLocalDate())),
            start.format(LOCK_TIME_FORMAT),
            duration,
        )

        ProviderLockRepeat.ONCE -> stringResource(
            R.string.setting_provider_guard_lock_summary_once,
            start.format(LOCK_DATE_TIME_FORMAT),
            duration,
        )
    }
}

@Composable
private fun lockSupportingText(lock: ProviderLockSchedule): String {
    val start = lock.parsedStart() ?: return ""
    val firstDate = if (lock.repeat == ProviderLockRepeat.WEEKLY) {
        val weekdays = lock.weekdays(start.toLocalDate())
        (0L..6L).map { start.toLocalDate().plusDays(it) }.firstOrNull { it.dayOfWeek in weekdays }
            ?: start.toLocalDate()
    } else {
        start.toLocalDate()
    }
    val end = LocalDateTime.of(firstDate, start.toLocalTime())
        .plusMinutes(lock.durationMinutes.coerceAtLeast(1).toLong())
    val endText = stringResource(
        R.string.setting_provider_guard_lock_end,
        end.format(LOCK_DATE_TIME_FORMAT),
    )
    val until = lock.parsedRepeatUntil()
    return if (lock.repeat != ProviderLockRepeat.ONCE && until != null) {
        endText + " · " + stringResource(
            R.string.setting_provider_guard_lock_until,
            until.format(DateTimeFormatter.ofPattern("MM-dd")),
        )
    } else {
        endText
    }
}

@Composable
private fun ProviderQuotaRefreshCard(
    guard: ProviderGuard,
    onGuardChange: (ProviderGuard) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val options = listOf(0, 30, 60, 120, 300, 900, 1800, 3600)
    CardGroup {
        item(
            onClick = { showDialog = true },
            headlineContent = { Text(stringResource(R.string.setting_provider_guard_refresh)) },
            supportingContent = {
                Text(
                    text = stringResource(R.string.setting_provider_guard_refresh_desc) +
                        " · " + intervalLabel(context, guard.quotaRefreshSeconds),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
    }
    if (showDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.setting_provider_guard_refresh)) },
            text = {
                val dismissThen = rememberDialogDismiss()
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    options.forEach { seconds ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    dismissThen {
                                        onGuardChange(guard.copy(quotaRefreshSeconds = seconds))
                                        showDialog = false
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = guard.quotaRefreshSeconds == seconds,
                                onClick = {
                                    dismissThen {
                                        onGuardChange(guard.copy(quotaRefreshSeconds = seconds))
                                        showDialog = false
                                    }
                                },
                            )
                            Text(intervalLabel(context, seconds))
                        }
                    }
                }
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { showDialog = false } }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun intervalLabel(context: Context, seconds: Int): String =
    when {
        seconds <= 0 -> context.getString(R.string.setting_provider_guard_refresh_off)
        seconds < 60 -> context.getString(R.string.setting_provider_guard_seconds, seconds)
        else -> formatGuardDuration(context, seconds / 60)
    }

@Composable
private fun ProviderRequestOverrideCard(
    guard: ProviderGuard,
    providerId: String,
    onGuardChange: (ProviderGuard) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val requestOverride = guard.requestOverride
    var curlText by remember(providerId) { mutableStateOf(requestOverride.curl) }
    LaunchedEffect(requestOverride.curl) {
        if (curlText != requestOverride.curl) curlText = requestOverride.curl
    }
    val error = if (requestOverride.enabled) requestOverride.validate() else null
    val updateOverride: (RequestOverride) -> Unit = { newOverride ->
        onGuardChange(guard.copy(requestOverride = newOverride))
    }
    CardGroup {
        item(
            onClick = { updateOverride(requestOverride.copy(enabled = !requestOverride.enabled)) },
            headlineContent = { Text(stringResource(R.string.setting_provider_guard_override)) },
            supportingContent = { Text(stringResource(R.string.setting_provider_guard_override_desc)) },
            trailingContent = {
                AppSwitch(
                    checked = requestOverride.enabled,
                    onCheckedChange = { enabled -> updateOverride(requestOverride.copy(enabled = enabled)) },
                )
            },
        )
        if (requestOverride.enabled) {
            formItem {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = curlText,
                        onValueChange = { text ->
                            curlText = text
                            updateOverride(requestOverride.copy(curl = text))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp),
                        label = { Text("cURL") },
                        placeholder = {
                            Text("curl 'https://api.example.com/v1/chat/completions' \\\n  -H 'Authorization: Bearer {{apiKey}}' \\\n  -d '{\"model\":\"{{model}}\",\"messages\":{{messages}}}'")
                        },
                        minLines = 6,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetbrainsMono),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    when {
                        error != null -> Text(
                            text = stringResource(R.string.setting_provider_guard_override_invalid, error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        requestOverride.curl.isNotBlank() -> Text(
                            text = stringResource(R.string.setting_provider_guard_override_valid),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val text = clipboard.getClipEntry()
                                        ?.clipData
                                        ?.getItemAt(0)
                                        ?.coerceToText(context)
                                        ?.toString()
                                    if (!text.isNullOrBlank()) {
                                        curlText = text
                                        updateOverride(requestOverride.copy(enabled = true, curl = text))
                                    }
                                }
                            }
                        ) {
                            Text(stringResource(R.string.setting_provider_guard_override_import))
                        }
                        TextButton(
                            onClick = {
                                curlText = ""
                                updateOverride(requestOverride.copy(curl = ""))
                            }
                        ) {
                            Text(stringResource(R.string.setting_provider_guard_override_clear))
                        }
                    }
                    Text(
                        text = stringResource(
                            R.string.setting_provider_guard_override_hint,
                            requestOverride.variableHint(),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun NumberField(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value) {
        if ((text.toIntOrNull() ?: 0) != value) text = value.toString()
    }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            val digits = input.filter { it.isDigit() }.take(9)
            text = digits
            onValueChange(digits.toIntOrNull() ?: 0)
        },
        modifier = modifier,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetbrainsMono),
    )
}

@Composable
private fun QuotaWindowSheet(
    visible: Boolean,
    initial: ProviderQuotaWindow?,
    onDismiss: () -> Unit,
    onConfirm: (ProviderQuotaWindow) -> Unit,
) {
    val base = initial ?: ProviderQuotaWindow(mode = ProviderQuotaWindowMode.FIRST_REQUEST)
    var amountText by remember { mutableStateOf(base.amount.coerceAtLeast(1).toString()) }
    var unit by remember { mutableStateOf(base.unit) }
    var mode by remember { mutableStateOf(base.mode) }
    var anchorDate by remember {
        mutableStateOf(
            base.anchorDate.takeIf { it.isNotBlank() }
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: naturalAnchor(base.unit)
        )
    }
    var anchorTime by remember {
        mutableStateOf(
            runCatching { LocalTime.parse(base.anchorTime) }.getOrDefault(LocalTime.MIDNIGHT)
        )
    }
    // 用户没动过起算时间时，换单位就跟着换成该单位的自然边界（周一 / 1 日 / 当天 0 点）
    var anchorTouched by remember { mutableStateOf(base.anchorDate.isNotBlank()) }
    var metric by remember { mutableStateOf(base.metric) }
    var limitText by remember { mutableStateOf(base.limit.takeIf { it > 0 }?.toString().orEmpty()) }
    var costLimitText by remember {
        mutableStateOf(base.costLimit.takeIf { it > 0 }?.let { it.formatCost() }.orEmpty())
    }
    val amount = amountText.toIntOrNull() ?: 0
    val limit = limitText.toIntOrNull() ?: 0
    val costLimit = costLimitText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val isCost = metric == ProviderQuotaMetric.COST
    val context = LocalContext.current
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits

    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = if (initial == null) stringResource(R.string.setting_provider_guard_window_add) else stringResource(R.string.setting_provider_guard_window_edit),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text(stringResource(R.string.setting_provider_guard_window_amount)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ProviderQuotaWindowUnit.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        colors = glassSegmentedButtonColors(),
                        selected = unit == item,
                        onClick = {
                            unit = item
                            if (!anchorTouched) anchorDate = naturalAnchor(item)
                        },
                        shape = SegmentedButtonDefaults.itemShape(
                            index,
                            ProviderQuotaWindowUnit.entries.size,
                        ),
                    ) {
                        Text(
                            stringResource(
                                when (item) {
                                    ProviderQuotaWindowUnit.MINUTE -> R.string.setting_provider_guard_unit_minute
                                    ProviderQuotaWindowUnit.HOUR -> R.string.setting_provider_guard_unit_hour
                                    ProviderQuotaWindowUnit.DAY -> R.string.setting_provider_guard_unit_day
                                    ProviderQuotaWindowUnit.WEEK -> R.string.setting_provider_guard_unit_week
                                    ProviderQuotaWindowUnit.MONTH -> R.string.setting_provider_guard_unit_month
                                }
                            )
                        )
                    }
                }
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ProviderQuotaMetric.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        colors = glassSegmentedButtonColors(),
                        selected = metric == item,
                        onClick = { metric = item },
                        shape = SegmentedButtonDefaults.itemShape(
                            index,
                            ProviderQuotaMetric.entries.size,
                        ),
                    ) {
                        Text(
                            stringResource(
                                when (item) {
                                    ProviderQuotaMetric.REQUESTS -> R.string.setting_provider_guard_metric_requests
                                    ProviderQuotaMetric.TOKENS -> R.string.setting_provider_guard_metric_tokens
                                    ProviderQuotaMetric.COST -> R.string.setting_provider_guard_metric_cost
                                }
                            )
                        )
                    }
                }
            }
            if (isCost) {
                OutlinedTextField(
                    value = costLimitText,
                    onValueChange = { input ->
                        val candidate = input.replace(',', '.')
                        if (candidate.length <= 12 && COST_INPUT_REGEX.matches(candidate)) {
                            costLimitText = candidate
                        }
                    },
                    label = { Text(stringResource(R.string.setting_provider_guard_window_cost_limit)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text(
                    text = stringResource(R.string.setting_provider_guard_window_cost_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it.filter { ch -> ch.isDigit() }.take(12) },
                    label = { Text(stringResource(R.string.setting_provider_guard_window_limit)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Text(
                text = stringResource(R.string.setting_provider_guard_window_mode),
                style = MaterialTheme.typography.bodyMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ProviderQuotaWindowMode.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        colors = glassSegmentedButtonColors(),
                        selected = mode == item,
                        onClick = { mode = item },
                        shape = SegmentedButtonDefaults.itemShape(
                            index,
                            ProviderQuotaWindowMode.entries.size,
                        ),
                    ) {
                        Text(
                            stringResource(
                                when (item) {
                                    ProviderQuotaWindowMode.ROLLING ->
                                        R.string.setting_provider_guard_window_mode_rolling

                                    ProviderQuotaWindowMode.FIXED ->
                                        R.string.setting_provider_guard_window_mode_fixed

                                    ProviderQuotaWindowMode.FIRST_REQUEST ->
                                        R.string.setting_provider_guard_window_mode_first_request
                                }
                            )
                        )
                    }
                }
            }
            Column {
                Text(
                    text = stringResource(
                        when (mode) {
                            ProviderQuotaWindowMode.ROLLING ->
                                R.string.setting_provider_guard_window_mode_rolling_desc

                            ProviderQuotaWindowMode.FIXED ->
                                R.string.setting_provider_guard_window_mode_fixed_desc

                            ProviderQuotaWindowMode.FIRST_REQUEST ->
                                R.string.setting_provider_guard_window_mode_first_request_desc
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MotionExpandCollapse(visible = mode == ProviderQuotaWindowMode.FIXED) {
                    Column(
                        modifier = Modifier.padding(top = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        PickerRow(
                            label = stringResource(R.string.setting_provider_guard_window_anchor_date),
                            value = anchorDate.format(LOCK_DATE_FORMAT),
                            onClick = {
                                pickDate(context, anchorDate) {
                                    anchorDate = it
                                    anchorTouched = true
                                }
                            },
                        )
                        PickerRow(
                            label = stringResource(R.string.setting_provider_guard_window_anchor_time),
                            value = anchorTime.format(LOCK_TIME_FORMAT),
                            onClick = {
                                pickTime(context, anchorTime) {
                                    anchorTime = it
                                    anchorTouched = true
                                }
                            },
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.setting_provider_guard_window_disabled),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (amount > 0 && (if (isCost) costLimit > 0 else limit > 0)) {
                Text(
                    text = stringResource(
                        R.string.setting_provider_guard_window_summary,
                        ProviderQuotaWindow(amount = amount, unit = unit).label(context),
                        stringResource(
                            when (metric) {
                                ProviderQuotaMetric.REQUESTS -> R.string.setting_provider_guard_metric_requests
                                ProviderQuotaMetric.TOKENS -> R.string.setting_provider_guard_metric_tokens
                                ProviderQuotaMetric.COST -> R.string.setting_provider_guard_window_cost_limit
                            }
                        ),
                        if (isCost) costLimit.formatCost() else limit.formatNumber(binaryUnits),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (mode == ProviderQuotaWindowMode.FIXED) {
                    val fixedWindow = (initial ?: ProviderQuotaWindow()).copy(
                        amount = amount,
                        unit = unit,
                        mode = ProviderQuotaWindowMode.FIXED,
                        anchorDate = anchorDate.format(LOCK_DATE_FORMAT),
                        anchorTime = anchorTime.format(LOCK_TIME_FORMAT),
                    )
                    fixedWindow.periodAt(emptyList(), System.currentTimeMillis()).resetAtMillis?.let { nextReset ->
                        Text(
                            text = stringResource(
                                R.string.setting_provider_guard_window_fixed_preview,
                                LocalDateTime.of(anchorDate, anchorTime).format(LOCK_DATE_TIME_FORMAT),
                                fixedWindow.label(context),
                                formatGuardTime(context, Instant.fromEpochMilliseconds(nextReset)),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = {
                        onConfirm(
                            (initial ?: ProviderQuotaWindow()).copy(
                                amount = amount,
                                unit = unit,
                                metric = metric,
                                limit = limit,
                                costLimit = costLimit,
                                mode = mode,
                                effectiveAt = if (mode != ProviderQuotaWindowMode.FIRST_REQUEST) {
                                    initial?.effectiveAt ?: 0L
                                } else {
                                    initial?.effectiveAt?.takeIf { it > 0 } ?: System.currentTimeMillis()
                                },
                                anchorDate = if (mode == ProviderQuotaWindowMode.FIXED) {
                                    anchorDate.format(LOCK_DATE_FORMAT)
                                } else {
                                    ""
                                },
                                anchorTime = if (mode == ProviderQuotaWindowMode.FIXED) {
                                    anchorTime.format(LOCK_TIME_FORMAT)
                                } else {
                                    "00:00"
                                },
                            )
                        )
                    },
                    enabled = amount > 0 && (if (isCost) costLimit > 0 else limit > 0),
                ) {
                    Text(stringResource(R.string.confirm))
                }
            }
        }
    }
}

@Composable
private fun LockScheduleSheet(
    visible: Boolean,
    initial: ProviderLockSchedule?,
    onDismiss: () -> Unit,
    onConfirm: (ProviderLockSchedule) -> Unit,
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf(LockScheduleDraft.from(initial)) }
    var showWeekdayPicker by remember { mutableStateOf(false) }
    val firstStartDate = draft.firstStartDate
    val totalMinutes = draft.totalMinutes

    if (showWeekdayPicker) {
        WeekdayPickerDialog(
            title = stringResource(R.string.setting_provider_guard_lock_weekday),
            selected = draft.selectedWeekdays,
            onDismiss = { showWeekdayPicker = false },
            onToggle = { day -> draft = draft.withWeekdayToggled(day) },
        )
    }

    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = if (initial == null) stringResource(R.string.setting_provider_guard_lock_add) else stringResource(R.string.setting_provider_guard_lock_edit),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerRow(
                label = stringResource(R.string.setting_provider_guard_lock_start_date),
                value = draft.startDate.format(LOCK_DATE_FORMAT),
                onClick = {
                    pickDate(context, draft.startDate) { picked ->
                        draft = draft.withStartDate(picked)
                    }
                },
            )
            PickerRow(
                label = stringResource(R.string.setting_provider_guard_lock_start_time),
                value = draft.startTime.format(LOCK_TIME_FORMAT),
                onClick = {
                    pickTime(context, draft.startTime) { picked ->
                        draft = draft.copy(startTime = picked)
                    }
                },
            )
            Text(
                text = stringResource(R.string.setting_provider_guard_lock_duration),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = draft.durationText,
                    onValueChange = { input ->
                        draft = draft.copy(durationText = input.filter { ch -> ch.isDigit() }.take(6))
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                SingleChoiceSegmentedButtonRow {
                    listOf(false, true).forEachIndexed { index, hours ->
                        SegmentedButton(
                            colors = glassSegmentedButtonColors(),
                            selected = draft.durationInHours == hours,
                            onClick = { draft = draft.withDurationInHours(hours) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) {
                            Text(
                                stringResource(
                                    if (hours) {
                                        R.string.setting_provider_guard_unit_hour
                                    } else {
                                        R.string.setting_provider_guard_unit_minute
                                    }
                                )
                            )
                        }
                    }
                }
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ProviderLockRepeat.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        colors = glassSegmentedButtonColors(),
                        selected = draft.repeat == item,
                        onClick = { draft = draft.withRepeat(item) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index,
                            ProviderLockRepeat.entries.size,
                        ),
                    ) {
                        Text(
                            stringResource(
                                when (item) {
                                    ProviderLockRepeat.ONCE -> R.string.setting_provider_guard_lock_once
                                    ProviderLockRepeat.DAILY -> R.string.setting_provider_guard_lock_daily
                                    ProviderLockRepeat.WEEKLY -> R.string.setting_provider_guard_lock_weekly
                                }
                            )
                        )
                    }
                }
            }
            if (draft.repeat == ProviderLockRepeat.WEEKLY) {
                PickerRow(
                    label = stringResource(R.string.setting_provider_guard_lock_weekday),
                    value = weekdayListLabel(draft.selectedWeekdays.sorted()),
                    onClick = { showWeekdayPicker = true },
                )
            }
            if (draft.repeat != ProviderLockRepeat.ONCE) {
                PickerRow(
                    label = stringResource(R.string.setting_provider_guard_lock_repeat_until),
                    value = draft.repeatUntil?.format(LOCK_DATE_FORMAT)
                        ?: stringResource(R.string.setting_provider_guard_lock_forever),
                    onClick = {
                        val fallback = if (draft.repeat == ProviderLockRepeat.WEEKLY) {
                            firstStartDate.plusWeeks(1)
                        } else {
                            firstStartDate.plusDays(1)
                        }
                        pickDate(
                            context = context,
                            initial = draft.repeatUntil ?: fallback,
                            minDate = firstStartDate,
                        ) { picked -> draft = draft.withRepeatUntil(picked) }
                    },
                )
                if (draft.repeatUntil != null) {
                    TextButton(onClick = { draft = draft.withRepeatUntil(null) }) {
                        Text(stringResource(R.string.setting_provider_guard_lock_forever))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_provider_guard_enabled),
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = draft.enabled,
                    onCheckedChange = { enabled -> draft = draft.copy(enabled = enabled) },
                )
            }
            if (draft.isValid) {
                val start = LocalDateTime.of(firstStartDate, draft.startTime)
                val end = start.plusMinutes(totalMinutes.toLong())
                Text(
                    text = stringResource(
                        R.string.setting_provider_guard_lock_preview,
                        start.format(LOCK_DATE_TIME_FORMAT),
                        end.format(LOCK_DATE_TIME_FORMAT),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    text = stringResource(R.string.setting_provider_guard_lock_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = { onConfirm(draft.toSchedule(initial)) },
                    enabled = draft.isValid,
                ) {
                    Text(stringResource(R.string.confirm))
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

private fun pickDate(
    context: Context,
    initial: LocalDate,
    minDate: LocalDate? = null,
    onPick: (LocalDate) -> Unit,
) {
    val initialDate = if (minDate != null && initial.isBefore(minDate)) minDate else initial
    DatePickerDialog(
        context,
        { _, year, month, day -> onPick(LocalDate.of(year, month + 1, day)) },
        initialDate.year,
        initialDate.monthValue - 1,
        initialDate.dayOfMonth,
    ).apply {
        if (minDate != null) {
            datePicker.minDate = minDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }.show()
}

private fun pickTime(context: Context, initial: LocalTime, onPick: (LocalTime) -> Unit) {
    TimePickerDialog(
        context,
        { _, hour, minute -> onPick(LocalTime.of(hour, minute)) },
        initial.hour,
        initial.minute,
        true,
    ).show()
}

/** 新的固定窗口默认落在单位的自然边界上：当天 0 点、本周一、本月 1 日 */
private fun naturalAnchor(unit: ProviderQuotaWindowUnit): LocalDate {
    val today = LocalDate.now()
    return when (unit) {
        ProviderQuotaWindowUnit.WEEK -> today.minusDays((today.dayOfWeek.value - 1).toLong())
        ProviderQuotaWindowUnit.MONTH -> today.withDayOfMonth(1)
        else -> today
    }
}

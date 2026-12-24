package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Calendar03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.style.Card
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.utils.formatCost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** OpenAGW 看板卡片骨架：标题 + 副标题 + 右侧操作槽，下面才是指标块或图表。 */
@Composable
internal fun StatsSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = adaptiveShape(20.dp),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    trailing()
                }
            }
            content()
        }
    }
}

private data class MetricItem(
    val label: String,
    val text: String,
    val counterValue: Float? = null,
    val counterFormat: ((Float) -> String)? = null,
)

@Composable
private fun StatsMetricGrid(metrics: List<MetricItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                pair.forEach { metric ->
                    StatsMetricBox(metric = metric, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** OpenAGW `.stat-box`：细描边小框、主色半粗数字在上，弱色标签在下，不放大图标。 */
@Composable
private fun StatsMetricBox(metric: MetricItem, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = adaptiveShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (metric.counterValue != null && metric.counterFormat != null) {
                AnimatedCounterText(
                    value = metric.counterValue,
                    format = metric.counterFormat,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            } else {
                AnimatedRefreshText(
                    text = metric.text,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            Text(
                text = metric.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun StatsOverviewCard(stats: AppStats) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val countFormat: (Float) -> String = { value -> formatCount(value.toLong(), binaryUnits) }
    val activeDays = activeRequestDays(stats.requestsPerDay)
    val metrics = listOf(
        MetricItem(
            label = stringResource(R.string.stats_page_total_conversations),
            text = formatCount(stats.totalConversations.toLong(), binaryUnits),
            counterValue = stats.totalConversations.toFloat(),
            counterFormat = countFormat,
        ),
        MetricItem(
            label = stringResource(R.string.stats_page_total_messages),
            text = formatCount(stats.totalMessages.toLong(), binaryUnits),
            counterValue = stats.totalMessages.toFloat(),
            counterFormat = countFormat,
        ),
        MetricItem(
            label = stringResource(R.string.stats_page_launch_count),
            text = formatCount(stats.launchCount.toLong(), binaryUnits),
            counterValue = stats.launchCount.toFloat(),
            counterFormat = countFormat,
        ),
        MetricItem(
            label = stringResource(R.string.stats_page_active_days),
            text = activeDays.toString(),
            counterValue = activeDays.toFloat(),
            counterFormat = { value -> value.toInt().toString() },
        ),
    )
    StatsSectionCard(
        title = stringResource(R.string.stats_page_overview_title),
        subtitle = stringResource(R.string.stats_page_overview_subtitle),
    ) {
        StatsMetricGrid(metrics)
    }
}

private fun rangeLabelRes(range: UsageRange): Int = when (range) {
    UsageRange.DAY -> R.string.stats_page_range_1d
    UsageRange.WEEK -> R.string.stats_page_range_7d
    UsageRange.MONTH -> R.string.stats_page_range_30d
    UsageRange.ALL -> R.string.stats_page_range_all
}

@Composable
internal fun UsageSummaryCard(
    usage: UsageStats?,
    range: UsageRange,
    customRange: ClosedRange<LocalDate>?,
    loading: Boolean,
    onRangeChange: (UsageRange) -> Unit,
    onCustomRangeChange: (ClosedRange<LocalDate>) -> Unit,
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val presetLabel = stringResource(rangeLabelRes(range))
    val subtitle = customRange?.let {
        "${it.start.format(dateFormatter)} – ${it.endInclusive.format(dateFormatter)}"
    } ?: "$presetLabel · Token"

    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val tokenFormat: (Float) -> String = { value -> formatTokens(value.toLong(), binaryUnits) }
    val costFormat: (Float) -> String = { value -> value.toDouble().formatCost() }
    val totals = usage?.totals
    val promptTokens = totals?.promptTokens ?: 0L
    val completionTokens = totals?.completionTokens ?: 0L
    val cachedTokens = totals?.cachedTokens ?: 0L
    val hitRate = if (promptTokens > 0) cachedTokens * 100.0 / promptTokens else null
    val hasPricing = usage?.hasPricing == true
    val totalCost = usage?.totalCost ?: 0.0

    StatsSectionCard(
        title = stringResource(R.string.stats_page_usage_title),
        subtitle = subtitle,
        trailing = {
            IconButton(onClick = { showDatePicker = true }) {
                Icon(
                    imageVector = HugeIcons.Calendar03,
                    contentDescription = stringResource(R.string.stats_page_range_custom),
                )
            }
        },
    ) {
        ConnectedChoiceButtons(
            options = UsageRange.entries,
            selected = if (customRange == null) range else null,
            onSelect = onRangeChange,
        ) { option, selected ->
            ConnectedChoiceLabel(
                text = stringResource(rangeLabelRes(option)),
                selected = selected,
            )
        }
        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
        }
        StatsMetricGrid(
            listOf(
                MetricItem(
                    label = stringResource(R.string.stats_page_input_tokens),
                    text = formatTokens(promptTokens, binaryUnits),
                    counterValue = promptTokens.toFloat(),
                    counterFormat = tokenFormat,
                ),
                MetricItem(
                    label = stringResource(R.string.stats_page_output_tokens),
                    text = formatTokens(completionTokens, binaryUnits),
                    counterValue = completionTokens.toFloat(),
                    counterFormat = tokenFormat,
                ),
                MetricItem(
                    label = stringResource(R.string.stats_page_cached_tokens),
                    text = formatTokens(cachedTokens, binaryUnits),
                    counterValue = cachedTokens.toFloat(),
                    counterFormat = tokenFormat,
                ),
                MetricItem(
                    label = stringResource(R.string.stats_page_cache_hit_rate),
                    text = hitRate?.let { "%.1f%%".format(it) } ?: "-",
                    counterValue = hitRate?.toFloat(),
                    counterFormat = { value -> "%.1f%%".format(value) },
                ),
            ),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.stats_page_total_cost),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (hasPricing) {
                    AnimatedCounterText(
                        value = totalCost.toFloat(),
                        format = { value -> value.toDouble().formatCost() },
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        text = "—",
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                text = stringResource(
                    if (hasPricing) R.string.stats_page_cost_hint else R.string.stats_page_cost_unset,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (usage != null && promptTokens + completionTokens == 0L) {
            Text(
                text = stringResource(R.string.stats_page_no_usage),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showDatePicker) {
        val today = LocalDate.now()
        val initial = customRange ?: range.days?.let { today.minusDays(it - 1L)..today }
        StatsDateRangeDialog(
            initialRange = initial,
            onDismiss = { showDatePicker = false },
            onSelect = {
                showDatePicker = false
                onCustomRangeChange(it)
            },
        )
    }
}

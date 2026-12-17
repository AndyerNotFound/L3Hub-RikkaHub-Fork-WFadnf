package me.rerere.rikkahub.ui.components.message

import me.rerere.rikkahub.data.model.effectiveContextWindow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.sum
import me.rerere.ai.provider.PriceRuleContext
import me.rerere.ai.provider.UsageCost
import me.rerere.ai.provider.estimateCost
import me.rerere.ai.provider.priceUnitTokens
import me.rerere.ai.ui.UIMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.MoneyBag02
import me.rerere.hugeicons.stroke.Repeat
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.TokenBreakdown
import me.rerere.rikkahub.data.model.TokenBucket
import me.rerere.rikkahub.data.model.TokenDestination
import me.rerere.rikkahub.data.model.buildTokenBreakdown
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.utils.formatCost
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.rikkahub.utils.toFixed
import java.text.NumberFormat
import java.time.Duration
import kotlin.math.roundToInt

/**
 * 详细模式下的生成指标行，挂在生成区域的统计块里。
 *
 * 只保留进度条没有的信息：平均 TTFT、TPS、每轮耗时、词间延迟，以及步数、费用、
 * 缓存命中和多步总计。输入/输出上下文占用已经由两条进度条表达，这里不再重复。
 */
@Composable
fun ChatMessageNerdLine(
    messages: List<UIMessage>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
) {
    val settings = LocalSettings.current
    val usageMessages = messages.filter { it.usage != null }
    if (usageMessages.isEmpty()) return
    val stats = remember(usageMessages) { usageMessages.conversationNerdStats() } ?: return
    val binaryUnits = settings.displaySetting.binaryUnits
    fun Int.statNumber() = if (settings.displaySetting.usageNumberFormat == UsageNumberFormat.FULL) {
        toString()
    } else formatNumber(binaryUnits)
    // 优先用每步入账时缓存的费用；旧消息没有快照时才按当前价目回退估算
    val cost = remember(
        usageMessages,
        settings.providers,
        binaryUnits,
    ) {
        usageMessages.fold(UsageCost()) { acc, message ->
            val messageCost = message.cost ?: if (message.costTracked) {
                UsageCost()
            } else {
                message.estimatedCost(settings, binaryUnits)
            }
            acc + messageCost
        }
    }
    val cached = stats.total.cachedTokens
    val hasMetrics = stats.avgTtftMillis != null || stats.tps != null ||
        stats.avgLatencyMillis != null || stats.interTokenMillis != null
    val hasExtras = stats.steps > 1 || cost.total > 0 || cached > 0
    if (!hasMetrics && !hasExtras) return

    val statsTextStyle = MaterialTheme.typography.labelSmall.copy(
        color = color,
        fontFeatureSettings = "tnum",
    )
    ProvideTextStyle(statsTextStyle) {
        CompositionLocalProvider(LocalContentColor provides color) {
            Column(
                modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (hasMetrics) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        stats.avgTtftMillis?.let {
                            StatsText(stringResource(R.string.chat_message_usage_ttft, it.durationLabel()))
                        }
                        stats.tps?.let {
                            StatsText(stringResource(R.string.chat_message_usage_tps, it.toFixed(1)))
                        }
                        stats.avgLatencyMillis?.let {
                            StatsText(stringResource(R.string.chat_message_usage_latency, it.durationLabel()))
                        }
                        stats.interTokenMillis?.let {
                            StatsText(stringResource(R.string.chat_message_usage_intertoken, "${it.toFixed(0)}ms"))
                        }
                    }
                }
                if (hasExtras) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (stats.steps > 1) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Repeat, stringResource(R.string.chat_message_usage_step_count)) },
                                content = { StatsText(stringResource(R.string.chat_message_usage_steps, stats.steps)) },
                            )
                        }
                        if (cost.total > 0) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.MoneyBag02, stringResource(R.string.chat_message_usage_cost)) },
                                content = { StatsText(cost.total.formatCost()) },
                            )
                        }
                        if (cached > 0) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Layers01, stringResource(R.string.chat_message_usage_cached)) },
                                content = {
                                    StatsText(stringResource(R.string.chat_message_usage_cached_inline, cached.statNumber()))
                                },
                            )
                        }
                        if (stats.steps > 1) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.ChartColumn, stringResource(R.string.chat_message_usage_total)) },
                                content = {
                                    StatsText(
                                        stringResource(
                                            R.string.chat_message_usage_total_tokens,
                                            (stats.total.promptTokens + stats.total.completionTokens)
                                                .statNumber(),
                                        )
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 单条消息的兼容入口；会话统计行走 [ChatMessageNerdLine] 的多消息重载。 */
@Composable
fun ChatMessageNerdLine(
    message: UIMessage,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
) = ChatMessageNerdLine(messages = listOf(message), modifier = modifier, color = color)

private fun Long.durationLabel(): String =
    if (this < 1000) "${this}ms" else "${(this / 1000f).toFixed(1)}s"

/**
 * 会话 Usage 看板：上下文取最近一次请求，其余数字按整段会话累计。
 */
@Composable
fun ConversationUsageDetails(
    messages: List<UIMessage>,
    contextLength: Int?,
    modifier: Modifier = Modifier,
) {
    val usageMessages = messages.filter { it.usage != null }
    if (usageMessages.isEmpty()) {
        Text(
            text = stringResource(R.string.chat_message_usage_empty),
            color = LocalContentColor.current.copy(alpha = 0.7f),
            modifier = modifier,
        )
        return
    }

    val settings = LocalSettings.current
    val binaryUnits = settings.displaySetting.binaryUnits
    val cost = remember(usageMessages, settings.providers, binaryUnits) {
        usageMessages.fold(UsageCost()) { acc, message ->
            val messageCost = message.cost ?: if (message.costTracked) {
                UsageCost()
            } else {
                message.estimatedCost(settings, binaryUnits)
            }
            acc + messageCost
        }
    }
    val stats = remember(usageMessages) { usageMessages.conversationNerdStats() } ?: return
    val breakdown = remember(messages, stats.lastUsage) {
        buildTokenBreakdown(messages, stats.lastUsage)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.padding(vertical = 4.dp),
    ) {
        ContextUsageBar(
            lastUsage = stats.lastUsage,
            contextLength = contextLength,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (breakdown.hasUsage) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TokenDestinationSection(
                    breakdown = breakdown,
                    modifier = Modifier.weight(1f),
                )
                ConversationStatsSection(
                    stats = stats,
                    cost = cost,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            ConversationStatsSection(
                stats = stats,
                cost = cost,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            )
        }
    }
}

/** 右列：会话累计的 Token、费用与性能指标。 */
@Composable
private fun ConversationStatsSection(
    stats: NerdStats,
    cost: UsageCost,
    modifier: Modifier = Modifier,
) {
    val fallbackTps = stats.tps ?: stats.durationMillis?.takeIf { it > 0 }?.let {
        stats.total.completionTokens.toFloat() / it * 1000
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.chat_message_usage_stats),
            style = MaterialTheme.typography.labelLarge,
        )
        UsageDetailRow(stringResource(R.string.chat_message_usage_step_count), stats.steps.toString())
        UsageDetailRow(stringResource(R.string.chat_message_usage_total_input), stats.total.promptTokens.exact())
        if (stats.total.cachedTokens > 0) {
            UsageDetailRow(stringResource(R.string.chat_message_usage_total_cached), stats.total.cachedTokens.exact())
        }
        UsageDetailRow(stringResource(R.string.chat_message_usage_total_output), stats.total.completionTokens.exact())
        UsageCostRows(cost)
        stats.avgTtftMillis?.let {
            UsageDetailRow(stringResource(R.string.chat_message_usage_ttft_label), it.durationLabel())
        }
        fallbackTps?.let {
            UsageDetailRow(stringResource(R.string.chat_message_usage_tps_label), "${it.toFixed(1)} tok/s")
        }
        stats.avgLatencyMillis?.let {
            UsageDetailRow(stringResource(R.string.chat_message_usage_latency_label), it.durationLabel())
        }
        stats.interTokenMillis?.let {
            UsageDetailRow(stringResource(R.string.chat_message_usage_tpot_label), "${it.toFixed(0)}ms")
        }
        stats.durationMillis?.let {
            UsageDetailRow(stringResource(R.string.chat_message_usage_duration), it.durationLabel())
        }
    }
}

/** 最近一次请求的输出速度，和 Usage 看板里的 tok/s 一致 */
fun UIMessage.usageTokenSpeed(): Float? {
    val usage = usage ?: return null
    return nerdStats(usage).tps
}

private data class UsageSegment(val label: String, val tokens: Int, val color: Color)

/**
 * 最后一次请求的上下文占用：缓存命中、未命中的输入、输出依次排开，剩下的是窗口里的空余
 */
@Composable
private fun ContextUsageBar(
    lastUsage: TokenUsage,
    contextLength: Int?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val segments = listOf(
        UsageSegment(stringResource(R.string.chat_message_usage_cached), lastUsage.cachedTokens, colorScheme.primary),
        UsageSegment(
            stringResource(R.string.chat_message_usage_input),
            (lastUsage.promptTokens - lastUsage.cachedTokens).coerceAtLeast(0),
            colorScheme.primary.copy(alpha = 0.45f),
        ),
        UsageSegment(stringResource(R.string.chat_message_usage_output), lastUsage.completionTokens, colorScheme.tertiary),
    ).filter { it.tokens > 0 }
    val contextTokens = lastUsage.promptTokens + lastUsage.completionTokens
    // 窗口未知或已经超出时，占用本身铺满整条
    val capacity = maxOf(contextLength ?: 0, contextTokens, 1)
    val hasFreeSpace = capacity > contextTokens
    val trackColor = colorScheme.surfaceContainerHighest
    val displaySetting = LocalSettings.current.displaySetting
    val pieChart = displaySetting.usagePieChart
    val binaryUnits = displaySetting.binaryUnits

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.chat_message_usage_context),
                color = LocalContentColor.current.copy(alpha = 0.7f),
                modifier = Modifier.weight(1f),
            )
            if (contextLength != null) {
                val fraction = contextTokens.toFloat() / contextLength
                Text(
                    text = "${contextTokens.formatNumber(binaryUnits)} / ${contextLength.formatNumber(binaryUnits)} · ${(fraction * 100).toFixed(0)}%",
                    color = if (fraction >= 0.9f) colorScheme.error else Color.Unspecified,
                )
            } else {
                Text(text = contextTokens.exact())
            }
        }
        if (pieChart) {
            UsagePie(
                segments = segments,
                capacity = capacity,
                contextTokens = contextTokens,
                hasFreeSpace = hasFreeSpace,
                trackColor = trackColor,
            )
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
            ) {
                val gap = 2.dp.toPx()
                val radius = CornerRadius(size.height / 2)
                // 每段之间留出间隔；还有空余时最后一段和空余之间也要留
                val gaps = if (hasFreeSpace) segments.size else segments.size - 1
                val available = size.width - gap * gaps
                var x = 0f
                segments.forEach { segment ->
                    if (x >= size.width) return@forEach
                    // 太小的段至少画成一个圆点，不然看不出来
                    val width = (segment.tokens.toFloat() / capacity * available).coerceAtLeast(size.height)
                    drawRoundRect(
                        color = segment.color,
                        topLeft = Offset(x, 0f),
                        size = Size(width.coerceAtMost(size.width - x), size.height),
                        cornerRadius = radius,
                    )
                    x += width + gap
                }
                if (hasFreeSpace && x < size.width) {
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(x, 0f),
                        size = Size(size.width - x, size.height),
                        cornerRadius = radius,
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            segments.forEach { segment ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(segment.color, CircleShape)
                    )
                    Text(
                        text = "${segment.label} ${segment.tokens.exact()}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/**
 * 上下文占用饼图：缓存命中、未命中输入、输出各占一段，剩余为窗口空余。
 */
@Composable
private fun UsagePie(
    segments: List<UsageSegment>,
    capacity: Int,
    contextTokens: Int,
    hasFreeSpace: Boolean,
    trackColor: Color,
) {
    val total = capacity.toFloat().coerceAtLeast(1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(76.dp)) {
            val strokeWidth = 12.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            var start = -90f
            segments.forEach { segment ->
                val sweep = 360f * segment.tokens / total
                drawArc(
                    color = segment.color,
                    startAngle = start,
                    sweepAngle = (sweep - 1.5f).coerceAtLeast(1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth),
                )
                start += sweep
            }
            if (hasFreeSpace) {
                val sweep = 360f * (capacity - contextTokens) / total
                drawArc(
                    color = trackColor,
                    startAngle = start,
                    sweepAngle = (sweep - 1.5f).coerceAtLeast(1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth),
                )
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.weight(1f),
        ) {
            segments.forEach { segment ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(modifier = Modifier.size(6.dp).background(segment.color, CircleShape))
                    Text(
                        text = segment.label,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = segment.tokens.exact(), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (hasFreeSpace) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(modifier = Modifier.size(6.dp).background(trackColor, CircleShape))
                    Text(
                        text = stringResource(R.string.chat_message_usage_free),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = (capacity - contextTokens).exact(),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/**
 * Token 去向：输入侧按内容分类估算后缩放到真实 promptTokens，输出侧拆思考与正文。
 */
@Composable
private fun TokenDestinationSection(
    breakdown: TokenBreakdown,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_message_usage_destination),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = "${breakdown.promptTotal.exact()} in / ${breakdown.completionTotal.exact()} out",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = LocalContentColor.current.copy(alpha = 0.6f),
            )
        }
        if (breakdown.promptBuckets.isNotEmpty()) {
            Text(
                text = "${stringResource(R.string.chat_message_usage_destination_input)} · " +
                    breakdown.promptTotal.exact(),
                style = MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current.copy(alpha = 0.6f),
            )
            TokenStackBar(
                buckets = breakdown.promptBuckets,
                total = breakdown.promptTotal,
            )
            breakdown.promptBuckets.forEach { bucket ->
                UsageDetailRow(
                    label = bucket.destination.label(),
                    value = "${bucket.tokens.exact()} · ${bucket.percentOf(breakdown.promptTotal)}%",
                )
            }
            if (breakdown.cachedTokens > 0) {
                UsageDetailRow(
                    label = stringResource(R.string.chat_message_usage_destination_cached),
                    value = "${breakdown.cachedTokens.exact()} · " +
                        "${(breakdown.cachedTokens * 100f / breakdown.promptTotal).roundToInt()}%",
                )
            }
        }
        if (breakdown.completionBuckets.isNotEmpty()) {
            Text(
                text = "${stringResource(R.string.chat_message_usage_destination_output)} · " +
                    breakdown.completionTotal.exact(),
                style = MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 4.dp),
            )
            TokenStackBar(
                buckets = breakdown.completionBuckets,
                total = breakdown.completionTotal,
            )
            breakdown.completionBuckets.forEach { bucket ->
                UsageDetailRow(
                    label = bucket.destination.label(),
                    value = "${bucket.tokens.exact()} · ${bucket.percentOf(breakdown.completionTotal)}%",
                )
            }
        }
        Text(
            text = stringResource(R.string.chat_message_usage_destination_hint),
            style = MaterialTheme.typography.labelSmall,
            color = LocalContentColor.current.copy(alpha = 0.5f),
        )
    }
}

private fun TokenBucket.percentOf(total: Int): Int =
    if (total > 0) (tokens * 100f / total).roundToInt() else 0

@Composable
private fun TokenDestination.label(): String = stringResource(
    when (this) {
        TokenDestination.SYSTEM -> R.string.chat_message_usage_destination_system
        TokenDestination.INPUT -> R.string.chat_message_usage_destination_user
        TokenDestination.HISTORY -> R.string.chat_message_usage_destination_history
        TokenDestination.TOOL -> R.string.chat_message_usage_destination_tool
        TokenDestination.REASONING -> R.string.chat_message_usage_destination_reasoning
        TokenDestination.OUTPUT -> R.string.chat_message_usage_destination_reply
    }
)

@Composable
private fun destinationColor(destination: TokenDestination): Color {
    val colors = MaterialTheme.colorScheme
    return when (destination) {
        TokenDestination.SYSTEM -> colors.outline
        TokenDestination.INPUT -> colors.primary
        TokenDestination.HISTORY -> colors.primary.copy(alpha = 0.5f)
        TokenDestination.TOOL -> colors.tertiary
        TokenDestination.REASONING -> colors.secondary
        TokenDestination.OUTPUT -> colors.tertiary
    }
}

@Composable
private fun TokenStackBar(
    buckets: List<TokenBucket>,
    total: Int,
) {
    if (total <= 0 || buckets.isEmpty()) return
    val colors = buckets.map { destinationColor(it.destination) }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(3.dp)),
    ) {
        var x = 0f
        buckets.forEachIndexed { i, bucket ->
            val width = size.width * bucket.tokens / total
            drawRect(
                color = colors[i],
                topLeft = Offset(x, 0f),
                size = Size((width - 1.dp.toPx()).coerceAtLeast(1f), size.height),
            )
            x += width
        }
    }
}

@Composable
private fun UsageCostRows(cost: UsageCost) {
    if (cost.total <= 0) return
    UsageDetailRow(stringResource(R.string.chat_message_usage_cost), cost.total.formatCost())
    if (cost.input > 0) {
        UsageDetailRow(stringResource(R.string.setting_provider_page_price_input), cost.input.formatCost())
    }
    if (cost.output > 0) {
        UsageDetailRow(stringResource(R.string.setting_provider_page_price_output), cost.output.formatCost())
    }
    if (cost.cacheHit > 0) {
        UsageDetailRow(stringResource(R.string.setting_provider_page_price_cache_hit), cost.cacheHit.formatCost())
    }
    if (cost.cacheWrite > 0) {
        UsageDetailRow(stringResource(R.string.setting_provider_page_price_cache_write), cost.cacheWrite.formatCost())
    }
    if (cost.cacheRead > 0) {
        UsageDetailRow(stringResource(R.string.setting_provider_page_price_cache_read), cost.cacheRead.formatCost())
    }
    if (cost.perCall > 0) {
        UsageDetailRow(stringResource(R.string.setting_provider_page_price_per_call), cost.perCall.formatCost())
    }
}

@Composable
private fun UsageDetailRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LocalContentColor.current.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun StatsIcon(imageVector: ImageVector, contentDescription: String) {
    Icon(
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = Modifier.size(12.dp)
    )
}

/** 统计行：固定占一行高度，内容放不下时交给最后一个元素省略，不换行 */
@Composable
private fun StatsLine(
    minHeight: Dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.heightIn(min = minHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** 统计行里的文字只占一行，超出宽度省略，数值变化不会把同行内容挤走 */
@Composable
private fun StatsText(text: String) {
    Text(text = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun StatsItem(
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        icon()
        content()
    }
}

internal data class NerdStats(
    val total: TokenUsage,
    val lastUsage: TokenUsage,
    val steps: Int,
    val contextTokens: Int,
    val durationMillis: Long?,
    val tps: Float?,
    // 多步消息的率值均取各步算术平均；旧消息没有逐步数据时回退到累计值。没有首 token 记录时为空
    val avgTtftMillis: Long?,
    val avgLatencyMillis: Long?,
    val interTokenMillis: Float?,
)

// 旧消息没有记录生成耗时，退回用创建到完成的总时长估算
private fun UIMessage.usageDurationMillis(): Long? = finishedAt?.let { finishedAt ->
    generationTimeMs ?: Duration.between(
        createdAt.toJavaLocalDateTime(),
        finishedAt.toJavaLocalDateTime()
    ).toMillis()
}?.takeIf { it > 0 }

private fun UIMessage.nerdStats(usage: TokenUsage): NerdStats {
    val last = lastRequestUsage() ?: usage
    val durationMillis = usageDurationMillis()
    val steps = (stepCount ?: 1).coerceAtLeast(1)
    val ttftTotal = firstTokenTimeMs
    val decodeMillis = generationTimeMs
    val rateCount = stepRateCount?.takeIf { it > 0 }
    val ttftSteps = firstTokenSteps?.takeIf { it > 0 } ?: steps
    val tpsSum = stepTpsSum
    val tpotSum = stepTpotSum
    val avgTps = if (rateCount != null && tpsSum != null) tpsSum / rateCount else null
    val avgTpot = if (rateCount != null && tpotSum != null) tpotSum / rateCount else null
    val avgTtftMillis = ttftTotal?.let { it / ttftSteps }
    return NerdStats(
        total = usage,
        lastUsage = last,
        steps = steps,
        contextTokens = last.promptTokens + last.completionTokens,
        durationMillis = durationMillis,
        tps = avgTps?.toFloat() ?: decodeMillis?.takeIf { it > 0 }?.let {
            usage.completionTokens.toFloat() / it * 1000
        },
        avgTtftMillis = avgTtftMillis,
        avgLatencyMillis = avgTtftMillis?.let { ttft ->
            decodeMillis?.let { decode -> ttft + decode / steps }
        },
        interTokenMillis = avgTpot?.toFloat()
            ?: decodeMillis?.takeIf { it > 0 && usage.completionTokens > 0 }?.let {
                it.toFloat() / usage.completionTokens
            },
    )
}

/** 会话口径：Token 与费用按历史消息累加，耗时类率值仍按各步取平均。 */
internal fun List<UIMessage>.conversationNerdStats(): NerdStats? {
    val usageMessages = filter { it.usage != null }
    if (usageMessages.isEmpty()) return null
    val total = usageMessages.fold(null as TokenUsage?) { acc, message -> acc.sum(message.usage) }
        ?: TokenUsage()
    val last = usageMessages.last().lastRequestUsage() ?: total
    val steps = usageMessages.sumOf { (it.stepCount ?: 1).coerceAtLeast(1) }
    val durations = usageMessages.mapNotNull { it.usageDurationMillis() }
    val durationMillis = durations.takeIf { it.isNotEmpty() }?.sum()
    val timed = usageMessages.filter { it.generationTimeMs != null }
    val decodeMillis = if (timed.size == usageMessages.size) {
        timed.sumOf { it.generationTimeMs!! }
    } else {
        null
    }
    val ttftTotal = usageMessages.mapNotNull { it.firstTokenTimeMs }
        .takeIf { it.isNotEmpty() }?.sum()
    val ttftSteps = usageMessages.sumOf { message ->
        if (message.firstTokenTimeMs != null) {
            message.firstTokenSteps?.takeIf { it > 0 } ?: (message.stepCount ?: 1).coerceAtLeast(1)
        } else {
            0
        }
    }
    val avgTtftMillis = if (ttftTotal != null && ttftSteps > 0) ttftTotal / ttftSteps else null
    val allRated = usageMessages.all {
        it.stepRateCount != null && it.stepTpsSum != null && it.stepTpotSum != null
    }
    val rateCount = usageMessages.sumOf { it.stepRateCount ?: 0 }
    val avgTps = if (allRated && rateCount > 0) {
        usageMessages.sumOf { it.stepTpsSum!! } / rateCount
    } else null
    val avgTpot = if (allRated && rateCount > 0) {
        usageMessages.sumOf { it.stepTpotSum!! } / rateCount
    } else null
    return NerdStats(
        total = total,
        lastUsage = last,
        steps = steps,
        contextTokens = last.promptTokens + last.completionTokens,
        durationMillis = durationMillis,
        tps = avgTps?.toFloat() ?: decodeMillis?.takeIf { it > 0 }?.let {
            total.completionTokens.toFloat() / it * 1000
        },
        avgTtftMillis = avgTtftMillis,
        avgLatencyMillis = avgTtftMillis?.let { ttft ->
            decodeMillis?.let { decode -> ttft + decode / steps }
        },
        interTokenMillis = avgTpot?.toFloat()
            ?: decodeMillis?.takeIf { it > 0 && total.completionTokens > 0 }?.let {
                it.toFloat() / total.completionTokens
            },
    )
}

private fun Int.exact(): String = NumberFormat.getIntegerInstance().format(this)

/**
 * 旧消息没有费用快照时的回退估算：按当前价目和最后一次请求的上下文算。
 * 新消息在 AgentLoop 里已经按每步入账，不应再走这里。
 */
private fun UIMessage.estimatedCost(settings: Settings, binaryUnits: Boolean): UsageCost {
    val messageUsage = usage ?: TokenUsage()
    return settings.findModelById(modelId)
        ?.pricing
        ?.estimateCost(
            usage = messageUsage,
            unitTokens = priceUnitTokens(binaryUnits),
            calls = stepCount ?: 1,
            context = priceRuleContext(lastUsage ?: messageUsage),
        )
        ?: UsageCost()
}

/** 变价规则按消息的生成时间和一次请求的 token 快照判断；多步消息传最后一次请求的 usage */
private fun UIMessage.priceRuleContext(usage: TokenUsage) = PriceRuleContext(
    atMillis = createdAt.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds(),
    promptTokens = usage.promptTokens.toLong(),
    completionTokens = usage.completionTokens.toLong(),
    cachedTokens = usage.cachedTokens.toLong(),
)

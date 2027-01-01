package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ContextMeterStyle
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
import me.rerere.rikkahub.data.model.contextUsageFraction
import me.rerere.rikkahub.data.model.contextUsagePercent
import me.rerere.rikkahub.data.model.isContextLimitReached
import me.rerere.rikkahub.ui.components.message.NerdStats
import me.rerere.rikkahub.ui.components.ui.CacheWaveProgressBar
import me.rerere.rikkahub.ui.components.ui.WaveProgressBar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.utils.compactMagnitude

internal val LocalFabUsage = compositionLocalOf<FabUsage?> { null }

internal data class FabUsage(
    val input: Int?,
    val limit: Int,
    val stats: NerdStats?,
    val running: Boolean,
    val detailed: Boolean,
    val showSpeed: Boolean,
    val onShowUsage: () -> Unit,
    val onShowStats: () -> Unit,
    val cachedInput: Int = 0,
    val output: Int? = null,
    val outputLimit: Int = 0,
    val generationSpeed: State<GenerationSpeed>? = null,
    val onMeterStyleChange: (ContextMeterStyle) -> Unit = {},
) {
    // 两条水位都取同一次请求，不能用会话累计值，也不互相借用上限。
    val fraction = input?.takeIf { limit > 0 }?.let { contextUsageFraction(it, limit) }
    val cachedFraction = fraction?.let { contextUsageFraction(cachedInput, limit).coerceAtMost(it) }
    val outputFraction = output?.takeIf { outputLimit > 0 }?.let { contextUsageFraction(it, outputLimit) }
}

@Composable
internal fun FabUsage.accent() = contextUsageColor(fraction ?: 0f)

@Composable
internal fun contextUsageColor(level: Float): androidx.compose.ui.graphics.Color {
    val colors = MaterialTheme.colorScheme
    return when {
        level >= 0.95f -> colors.error
        level >= 0.80f -> colors.tertiary
        else -> colors.primary
    }
}

private data class MeterReading(
    val label: String,
    val value: String,
    val percent: Int,
    val fraction: Float,
    val cachedFraction: Float? = null,
)

/** 读数直接叠在聊天背景上；进度看最近一次请求，底下两行仍是整个会话的累计。 */
@Composable
internal fun ContextUsageMeter(data: FabUsage, interactive: Boolean) {
    val display = LocalSettings.current.displaySetting
    val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val running = data.running && LocalAnimationsEnabled.current
    val onShowUsage = data.onShowUsage
    val click = if (interactive) Modifier.combinedClickable(
        role = Role.Button,
        onClick = onShowUsage,
        onLongClickLabel = stringResource(R.string.stats_page_title),
        onLongClick = data.onShowStats,
    ) else Modifier
    fun number(count: Int) = formatUsageNumber(count, display.usageNumberFormat, display.binaryUnits)

    val input = if (data.input != null && data.fraction != null) {
        MeterReading(
            label = stringResource(R.string.chat_message_usage_input),
            value = stringResource(R.string.chat_page_context_meter_absolute, number(data.input), number(data.limit)),
            percent = contextUsagePercent(data.input, data.limit),
            fraction = data.fraction,
            cachedFraction = data.cachedFraction,
        )
    } else null
    val output = if (data.output != null && data.outputFraction != null) {
        MeterReading(
            label = stringResource(R.string.chat_message_usage_output),
            value = stringResource(R.string.chat_page_context_meter_absolute, number(data.output), number(data.outputLimit)),
            percent = contextUsagePercent(data.output, data.outputLimit),
            fraction = data.outputFraction,
        )
    } else null
    val readings = listOfNotNull(input, output)
    val full = display.usageNumberFormat == UsageNumberFormat.FULL
    ContextMeterSwitcher(
        style = display.contextMeterStyle,
        interactive = interactive,
        onStyleChange = data.onMeterStyleChange,
        modifier = click,
        header = {
            if (data.showSpeed) {
                val stats = data.stats
                val speed = if (stats != null) stats.tps else null
                Text(
                    text = speed?.let { "%.1f tok/s".format(it) } ?: "— tok/s",
                    style = style,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (input == null) Text(stringResource(R.string.chat_message_usage_empty), style = style)
        },
        bars = { visible ->
            // 按扣掉速度表之后的实际宽度判断，窄窗/大字体下让轨道独占一行。
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val inlineWidth = if (full) 300.dp else 240.dp
                val stacked = maxWidth < inlineWidth * LocalDensity.current.fontScale
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    readings.forEach { ContextMeterRow(it, running && visible, stacked) }
                }
            }
        },
        rings = { ContextUsageRings(readings, full) },
        gauge = {
            if (data.showSpeed) TokenSpeedGauge(data.generationSpeed, data.running, data.stats?.tps)
        },
        footer = {
            if (isContextLimitReached(data.input, data.limit)) {
                Text(
                    stringResource(R.string.chat_page_context_limit_reached),
                    style = style,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            UsageLines(data.stats, Alignment.CenterStart) { stats ->
                if (stats != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${stringResource(R.string.chat_message_usage_input)} ${number(stats.total.promptTokens)} · " +
                                "${stringResource(R.string.chat_message_usage_cached)} ${number(stats.total.cachedTokens)}",
                            style = style,
                        )
                        Text(
                            text = "${stringResource(R.string.chat_message_usage_output)} ${number(stats.total.completionTokens)} · " +
                                "${stringResource(R.string.chat_message_usage_total)} ${number(stats.total.promptTokens + stats.total.completionTokens)}",
                            style = style,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun ContextMeterRow(reading: MeterReading, running: Boolean, stacked: Boolean) {
    val (label, value, percent, fraction, cachedFraction) = reading
    val colors = MaterialTheme.colorScheme
    val accent = contextUsageColor(fraction)
    val trackColor = colors.onSurface.copy(alpha = 0.18f)
    val style = MaterialTheme.typography.labelSmall
    val track: @Composable (Modifier) -> Unit = { modifier ->
        if (cachedFraction != null) {
            CacheWaveProgressBar(
                fraction = fraction,
                cachedFraction = cachedFraction,
                running = running,
                modifier = modifier,
                cacheColor = accent,
                missColor = if (accent == colors.tertiary) colors.secondary else colors.tertiary,
                trackColor = trackColor,
            )
        } else {
            WaveProgressBar(fraction, running, modifier, accent, trackColor)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, Modifier.widthIn(min = 40.dp), color = colors.onSurfaceVariant, style = style)
        if (!stacked) track(Modifier.weight(1f))
        Text(
            text = "$value · $percent%",
            style = style,
            fontFamily = FontFamily.Monospace,
            color = accent,
            textAlign = TextAlign.End,
            modifier = if (stacked) Modifier.weight(1f) else Modifier.widthIn(min = 128.dp),
        )
    }
    if (stacked) track(Modifier.fillMaxWidth())
}

/** 两环共用一个速度表。完整数字或放大字体下可上下排列，不截掉分母。 */
@Composable
private fun ContextUsageRings(readings: List<MeterReading>, full: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val minWidth = if (full) 164.dp else 124.dp
        if (readings.size > 1 && maxWidth < minWidth * 2 * scale + 8.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                readings.forEach { TokenUsageRingStat(it, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                readings.forEach { TokenUsageRingStat(it, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TokenUsageRingStat(reading: MeterReading, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val accent = contextUsageColor(reading.fraction)
    val miss = if (accent == colors.tertiary) colors.secondary else colors.tertiary
    val style = MaterialTheme.typography.labelSmall
    val fill = motionFloatAsState(reading.fraction, 200, "usageRingFill")
    val cache = motionFloatAsState(reading.cachedFraction ?: 0f, 200, "usageRingCache")
    val diameter = maxOf(46.dp, 16.dp + 24.dp * LocalDensity.current.fontScale)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = 4.dp.toPx()
                val edge = size.minDimension - stroke
                if (edge <= 0f) return@Canvas
                val arc = Size(edge, edge)
                val origin = Offset(center.x - edge / 2f, center.y - edge / 2f)
                val pen = Stroke(width = stroke, cap = StrokeCap.Round)
                drawCircle(colors.onSurface.copy(alpha = 0.18f), radius = edge / 2f, style = pen)
                val total = fill.value.coerceIn(0f, 1f)
                val cached = cache.value.coerceIn(0f, total)
                // 与输入条同色同分母：先画整段占用，再覆盖缓存命中的前缀；输出不分段。
                if (total > 0f) {
                    val base = if (reading.cachedFraction == null) accent else miss
                    drawArc(base, -90f, total * 360f, false, origin, arc, style = pen)
                }
                if (cached > 0f) drawArc(accent, -90f, cached * 360f, false, origin, arc, style = pen)
            }
            Text(
                text = "${reading.percent}%",
                style = style,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = accent,
                maxLines = 1,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(reading.label, style = style, color = colors.onSurfaceVariant)
            Text(reading.value, style = style, fontFamily = FontFamily.Monospace, color = accent)
        }
    }
}

@Composable
private fun UsageLines(
    stats: NerdStats?,
    alignment: Alignment,
    content: @Composable (NerdStats?) -> Unit,
) {
    val spec = rememberFixedSpec<Float>(160)
    AnimatedContent(
        targetState = stats,
        contentKey = { it != null },
        contentAlignment = alignment,
        transitionSpec = { (fadeIn(spec) togetherWith fadeOut(spec)).using(null) },
        label = "usageAvailability",
    ) { sample -> content(sample) }
}

/** 跟随「用量数字格式」设置：完整=原样整数，简要=紧凑量级，自动=在统计栏按简要显示。 */
private fun formatUsageNumber(count: Int, format: UsageNumberFormat, binary: Boolean): String =
    if (format == UsageNumberFormat.FULL) {
        count.toString()
    } else {
        compactMagnitude(count.toLong(), binary)?.let { (value, unit) -> "%.1f%s".format(value, unit) }
            ?: count.toString()
    }

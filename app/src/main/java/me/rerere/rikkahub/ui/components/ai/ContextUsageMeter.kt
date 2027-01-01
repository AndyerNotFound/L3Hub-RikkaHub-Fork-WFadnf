package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import me.rerere.rikkahub.ui.components.ui.CacheWaveProgressBar
import me.rerere.rikkahub.ui.components.ui.WaveProgressBar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.utils.compactMagnitude

internal val LocalFabUsage = compositionLocalOf<FabUsage?> { null }

internal data class FabUsage(
    val input: Int?,
    val limit: Int,
    val running: Boolean,
    val cachedInput: Int = 0,
    val output: Int? = null,
    val outputLimit: Int = 0,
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

/** 顶栏看板与输入栏共用最近一次请求的水位；会话累计由看板单独展示。 */
@Composable
internal fun ContextUsageMeter(data: FabUsage, onStyleChange: (ContextMeterStyle) -> Unit) {
    val display = LocalSettings.current.displaySetting
    val running = data.running && LocalAnimationsEnabled.current
    val showBars = display.contextMeterStyle == ContextMeterStyle.RING
    val next = if (showBars) ContextMeterStyle.BAR else ContextMeterStyle.RING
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
    if (readings.isEmpty()) return
    ContextMeterSwitcher(
        style = display.contextMeterStyle,
        onStyleChange = onStyleChange,
        modifier = Modifier.clickable(
            role = Role.Button,
            onClickLabel = stringResource(if (showBars) R.string.usage_show_bars else R.string.usage_show_rings),
            onClick = { onStyleChange(next) },
        ),
        bars = { visible ->
            // 按看板实际宽度判断，窄窗/大字体下让轨道独占一行。
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val inlineWidth = if (full) 300.dp else 240.dp
                val stacked = maxWidth < inlineWidth * LocalDensity.current.fontScale
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    readings.forEach { ContextMeterRow(it, running && visible, stacked) }
                }
            }
        },
        rings = { ContextUsageRings(readings, full) },
    )
    if (isContextLimitReached(data.input, data.limit)) {
        Text(
            stringResource(R.string.chat_page_context_limit_reached),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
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

/** 完整数字或放大字体下可上下排列，不截掉分母。 */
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

/** 跟随「用量数字格式」设置：完整=原样整数，简要=紧凑量级，自动=在统计栏按简要显示。 */
private fun formatUsageNumber(count: Int, format: UsageNumberFormat, binary: Boolean): String =
    if (format == UsageNumberFormat.FULL) {
        count.toString()
    } else {
        compactMagnitude(count.toLong(), binary)?.let { (value, unit) -> "%.1f%s".format(value, unit) }
            ?: count.toString()
    }

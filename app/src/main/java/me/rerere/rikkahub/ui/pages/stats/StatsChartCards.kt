package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.utils.formatCost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private enum class StatsChartMode { BAR, LINE }

private enum class BreakdownChartMode { BARS, PIE }

/** OpenAGW `.chart-tabs`：细描边圆胶囊里放紧凑选项，选中项用 secondaryContainer 填充。 */
@Composable
private fun <T> StatsModeSwitch(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(modifier = Modifier.padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { option ->
                val active = option == selected
                Surface(
                    onClick = { onSelect(option) },
                    shape = CircleShape,
                    color = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ) {
                    Box(
                        modifier = Modifier.height(28.dp).padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label(option),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun UsageTrendCard(usage: UsageStats) {
    var mode by rememberSaveable { mutableStateOf(StatsChartMode.BAR) }
    var selectedIndex by rememberSaveable(
        usage.range,
        usage.points.firstOrNull()?.date,
        usage.points.lastOrNull()?.date,
    ) { mutableStateOf<Int?>(null) }
    val selected = selectedIndex?.let { usage.points.getOrNull(it) }
    val dateFormatter = remember(usage.byMonth) {
        if (usage.byMonth) DateTimeFormatter.ofPattern("yyyy-MM")
        else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    }

    StatsSectionCard(
        title = stringResource(R.string.stats_page_trend_title),
        subtitle = stringResource(
            if (usage.byMonth) R.string.stats_page_usage_monthly else R.string.stats_page_usage_daily,
        ),
        trailing = {
            StatsModeSwitch(
                options = listOf(StatsChartMode.BAR, StatsChartMode.LINE),
                selected = mode,
                label = { option ->
                    stringResource(
                        when (option) {
                            StatsChartMode.BAR -> R.string.stats_page_chart_bar
                            StatsChartMode.LINE -> R.string.stats_page_chart_line
                        },
                    )
                },
                onSelect = { option -> mode = option },
            )
        },
    ) {
        UsageReadout(
            label = selected?.date?.format(dateFormatter)
                ?: stringResource(R.string.stats_page_usage_period_total),
            promptTokens = selected?.promptTokens ?: usage.totals.promptTokens,
            cachedTokens = selected?.cachedTokens ?: usage.totals.cachedTokens,
            completionTokens = selected?.completionTokens ?: usage.totals.completionTokens,
            cost = selected?.cost ?: usage.totalCost,
        )
        if (mode == StatsChartMode.BAR) {
            UsageColumnChart(
                points = usage.points,
                byMonth = usage.byMonth,
                selectedIndex = selectedIndex,
                onSelect = { index -> selectedIndex = index.takeIf { it != selectedIndex } },
            )
        } else {
            UsageLineChart(
                points = usage.points,
                byMonth = usage.byMonth,
                selectedIndex = selectedIndex,
                onSelect = { index -> selectedIndex = index.takeIf { it != selectedIndex } },
            )
        }
    }
}

@Composable
private fun UsageReadout(
    label: String,
    promptTokens: Long,
    cachedTokens: Long,
    completionTokens: Long,
    cost: Double,
) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val inputLabel = stringResource(R.string.chat_message_usage_input)
    val cachedLabel = stringResource(R.string.chat_message_usage_cached)
    val outputLabel = stringResource(R.string.chat_message_usage_output)
    val costLabel = stringResource(R.string.stats_page_cost)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AnimatedRefreshText(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AnimatedCounterText(
            value = (promptTokens + completionTokens).toFloat(),
            format = { value -> formatTokens(value.toLong(), binaryUnits) },
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                inputLabel to promptTokens,
                cachedLabel to cachedTokens,
                outputLabel to completionTokens,
            ).forEach { (itemLabel, tokens) ->
                AnimatedCounterText(
                    value = tokens.toFloat(),
                    format = { current -> "$itemLabel ${formatTokens(current.toLong(), binaryUnits)}" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (cost > 0) {
                AnimatedCounterText(
                    value = cost.toFloat(),
                    format = { current -> "$costLabel ${current.toDouble().formatCost()}" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UsageColumnChart(
    points: List<UsagePoint>,
    byMonth: Boolean,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val axisMax = remember(points) { niceCeil(points.maxOfOrNull { it.totalTokens } ?: 0L) }
    val yLabels = remember(axisMax, labelStyle, binaryUnits) {
        listOf(axisMax, axisMax / 2, 0L).map { textMeasurer.measure(formatAxis(it, binaryUnits), labelStyle) }
    }
    val xFormatter = remember(byMonth) { DateTimeFormatter.ofPattern(if (byMonth) "yyyy-MM" else "M/d") }
    val xLabels = remember(points, labelStyle) {
        val indexes = if (points.size >= 3) listOf(0, points.lastIndex / 2, points.lastIndex) else points.indices.toList()
        indexes.map { it to textMeasurer.measure(points[it].date.format(xFormatter), labelStyle) }
    }
    val axisWidth = (yLabels.maxOfOrNull { it.size.width } ?: 0).toFloat()
    val chartProgress = remember { Animatable(0f) }
    LaunchedEffect(points, axisMax) {
        chartProgress.snapTo(0f)
        chartProgress.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .pointerInput(points.size, axisWidth) {
                detectTapGestures { offset ->
                    val plotLeft = axisWidth + 8.dp.toPx()
                    if (points.isEmpty() || offset.x < plotLeft) return@detectTapGestures
                    val slot = (size.width - plotLeft) / points.size
                    onSelect(((offset.x - plotLeft) / slot).toInt().coerceIn(points.indices))
                }
            },
    ) {
        val plotLeft = axisWidth + 8.dp.toPx()
        val xLabelHeight = (xLabels.maxOfOrNull { it.second.size.height } ?: 0) + 6.dp.toPx()
        val plotTop = yLabels.first().size.height / 2f
        val plotBottom = size.height - xLabelHeight
        val plotHeight = plotBottom - plotTop
        val plotWidth = size.width - plotLeft

        yLabels.forEachIndexed { index, label ->
            val y = plotTop + plotHeight * index / 2f
            drawLine(
                color = colorScheme.outlineVariant,
                start = Offset(plotLeft, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
            drawText(label, topLeft = Offset(axisWidth - label.size.width, y - label.size.height / 2f))
        }

        if (points.isEmpty() || axisMax <= 0) return@Canvas
        val slot = plotWidth / points.size
        val gap = minOf(2.dp.toPx(), slot * 0.3f)
        val barWidth = minOf(24.dp.toPx(), slot - gap).coerceAtLeast(1f)
        val radius = minOf(4.dp.toPx(), barWidth / 2)
        val growth = chartProgress.value
        points.forEachIndexed { index, point ->
            if (point.totalTokens <= 0) return@forEachIndexed
            val rawHeight = point.totalTokens.toFloat() / axisMax * plotHeight * growth
            if (rawHeight <= 0f) return@forEachIndexed
            val height = rawHeight.coerceAtLeast(1.dp.toPx())
            val left = plotLeft + slot * index + (slot - barWidth) / 2
            val color = if (selectedIndex == null || selectedIndex == index) {
                colorScheme.primary
            } else {
                colorScheme.primary.copy(alpha = 0.35f)
            }
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = left,
                        top = plotBottom - height,
                        right = left + barWidth,
                        bottom = plotBottom,
                        topLeftCornerRadius = CornerRadius(radius),
                        topRightCornerRadius = CornerRadius(radius),
                        bottomLeftCornerRadius = CornerRadius.Zero,
                        bottomRightCornerRadius = CornerRadius.Zero,
                    ),
                )
            }
            drawPath(path, color)
        }

        xLabels.forEach { (index, label) ->
            val center = plotLeft + slot * (index + 0.5f)
            val x = (center - label.size.width / 2f).coerceIn(plotLeft, size.width - label.size.width)
            drawText(label, topLeft = Offset(x, size.height - label.size.height))
        }
    }
}

/** OpenAGW 双线趋势：输入 primary、输出 tertiary，点按位置同样驱动上方读数行。 */
@Composable
private fun UsageLineChart(
    points: List<UsagePoint>,
    byMonth: Boolean,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val axisMax = remember(points) {
        niceCeil(points.maxOfOrNull { maxOf(it.promptTokens, it.completionTokens) } ?: 0L)
    }
    val yLabels = remember(axisMax, labelStyle, binaryUnits) {
        listOf(axisMax, axisMax / 2, 0L).map { textMeasurer.measure(formatAxis(it, binaryUnits), labelStyle) }
    }
    val xFormatter = remember(byMonth) { DateTimeFormatter.ofPattern(if (byMonth) "yyyy-MM" else "M/d") }
    val xLabels = remember(points, labelStyle) {
        val indexes = if (points.size >= 3) listOf(0, points.lastIndex / 2, points.lastIndex) else points.indices.toList()
        indexes.map { it to textMeasurer.measure(points[it].date.format(xFormatter), labelStyle) }
    }
    val axisWidth = (yLabels.maxOfOrNull { it.size.width } ?: 0).toFloat()
    val lineProgress = remember { Animatable(0f) }
    LaunchedEffect(points, axisMax) {
        lineProgress.snapTo(0f)
        lineProgress.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendLabel(
                color = colorScheme.primary,
                text = stringResource(R.string.chat_message_usage_input),
            )
            LegendLabel(
                color = colorScheme.tertiary,
                text = stringResource(R.string.chat_message_usage_output),
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .pointerInput(points.size, axisWidth) {
                    detectTapGestures { offset ->
                        val plotLeft = axisWidth + 8.dp.toPx()
                        if (points.isEmpty() || offset.x < plotLeft) return@detectTapGestures
                        val slot = (size.width - plotLeft) / points.size
                        onSelect(((offset.x - plotLeft) / slot).toInt().coerceIn(points.indices))
                    }
                },
        ) {
            val plotLeft = axisWidth + 8.dp.toPx()
            val xLabelHeight = (xLabels.maxOfOrNull { it.second.size.height } ?: 0) + 6.dp.toPx()
            val plotTop = yLabels.first().size.height / 2f
            val plotBottom = size.height - xLabelHeight
            val plotHeight = plotBottom - plotTop
            val plotWidth = size.width - plotLeft

            yLabels.forEachIndexed { index, label ->
                val y = plotTop + plotHeight * index / 2f
                drawLine(
                    color = colorScheme.outlineVariant,
                    start = Offset(plotLeft, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
                drawText(label, topLeft = Offset(axisWidth - label.size.width, y - label.size.height / 2f))
            }
            if (points.isEmpty() || axisMax <= 0) return@Canvas

            val slot = plotWidth / points.size
            fun xAt(index: Int) = plotLeft + slot * index + slot / 2f
            fun yAt(value: Long) = plotBottom - plotHeight * (value.toFloat() / axisMax) * lineProgress.value

            selectedIndex?.let { selected ->
                if (selected in points.indices) {
                    drawLine(
                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        start = Offset(xAt(selected), plotTop),
                        end = Offset(xAt(selected), plotBottom),
                        strokeWidth = 1f,
                    )
                }
            }

            listOf(
                points.map { it.promptTokens } to colorScheme.primary,
                points.map { it.completionTokens } to colorScheme.tertiary,
            ).forEach { (values, color) ->
                val path = Path()
                values.forEachIndexed { index, value ->
                    val x = xAt(index)
                    val y = yAt(value)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                values.forEachIndexed { index, value ->
                    val selected = selectedIndex == null || selectedIndex == index
                    drawCircle(
                        color = color.copy(alpha = if (selected) 1f else 0.4f),
                        radius = (if (selectedIndex == index) 3.5.dp else 2.4.dp).toPx(),
                        center = Offset(xAt(index), yAt(value)),
                    )
                }
            }

            xLabels.forEach { (index, label) ->
                val center = plotLeft + slot * (index + 0.5f)
                val x = (center - label.size.width / 2f).coerceIn(plotLeft, size.width - label.size.width)
                drawText(label, topLeft = Offset(x, size.height - label.size.height))
            }
        }
    }
}

@Composable
private fun LegendLabel(color: Color, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal data class RankingItem(
    val label: String,
    val tokens: Long,
    val cost: Double = 0.0,
)

@Composable
private fun compactRows(items: List<RankingItem>): List<RankingItem> {
    val otherLabel = stringResource(R.string.stats_page_other)
    return remember(items, otherLabel) {
        val sorted = items.filter { it.tokens > 0 }.sortedByDescending { it.tokens }
        if (sorted.size <= RANKING_LIMIT) {
            sorted
        } else {
            val rest = sorted.drop(RANKING_LIMIT - 1)
            sorted.take(RANKING_LIMIT - 1) + RankingItem(
                label = otherLabel,
                tokens = rest.sumOf { it.tokens },
                cost = rest.sumOf { it.cost },
            )
        }
    }
}

private const val RANKING_LIMIT = 8

/** 模型与来源共用同一张可切换「条形 / 饼图」的分布卡。 */
@Composable
internal fun UsageBreakdownCard(title: String, items: List<RankingItem>) {
    var mode by rememberSaveable(title) { mutableStateOf(BreakdownChartMode.BARS) }
    val rows = compactRows(items)
    StatsSectionCard(
        title = title,
        subtitle = stringResource(R.string.stats_page_token_distribution),
        trailing = {
            StatsModeSwitch(
                options = listOf(BreakdownChartMode.BARS, BreakdownChartMode.PIE),
                selected = mode,
                label = { option ->
                    stringResource(
                        when (option) {
                            BreakdownChartMode.BARS -> R.string.stats_page_chart_bars
                            BreakdownChartMode.PIE -> R.string.stats_page_chart_pie
                        },
                    )
                },
                onSelect = { option -> mode = option },
            )
        },
    ) {
        if (rows.isEmpty()) {
            Text(
                text = stringResource(R.string.stats_page_no_usage),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (mode == BreakdownChartMode.BARS) {
            val total = rows.sumOf { it.tokens }
            val max = rows.maxOf { it.tokens }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { item ->
                    RankingRow(
                        label = item.label,
                        tokens = item.tokens,
                        cost = item.cost,
                        fraction = item.tokens.toFloat() / max,
                        total = total,
                    )
                }
            }
        } else {
            UsagePieContent(rows = rows.map { it.label to it.tokens })
        }
    }
}

@Composable
private fun UsagePieContent(rows: List<Pair<String, Long>>) {
    if (rows.isEmpty()) return
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val total = rows.sumOf { it.second }.coerceAtLeast(1)
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.error,
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer,
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.outline,
    )
    val pieProgress = remember { Animatable(0f) }
    LaunchedEffect(rows) {
        pieProgress.snapTo(0f)
        pieProgress.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(modifier = Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 18.dp.toPx()
                val growth = pieProgress.value
                var start = -90f
                rows.forEachIndexed { index, row ->
                    val sweep = row.second.toFloat() / total * 360f
                    if (growth > 0f) {
                        drawArc(
                            color = colors[index % colors.size],
                            startAngle = start + 1.5f,
                            sweepAngle = (sweep * growth - 3f).coerceAtLeast(1f),
                            useCenter = false,
                            style = Stroke(width = stroke),
                        )
                    }
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedCounterText(
                    value = total.toFloat(),
                    format = { value -> formatTokens(value.toLong(), binaryUnits) },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Token",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            rows.forEachIndexed { index, (label, tokens) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(colors[index % colors.size]))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    AnimatedCounterText(
                        value = tokens * 100f / total,
                        format = { value -> "%.0f%%".format(value) },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RankingRow(
    label: String,
    tokens: Long,
    cost: Double,
    fraction: Float,
    total: Long,
) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val barColor = MaterialTheme.colorScheme.primary
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "rankingFraction",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AnimatedCounterText(
                value = tokens.toFloat(),
                format = { current ->
                    val currentTokens = current.toLong()
                    val share = if (total > 0) currentTokens.toFloat() / total else 0f
                    buildString {
                        append(formatTokens(currentTokens, binaryUnits))
                        append(" · ${"%.0f".format(share * 100)}%")
                        if (cost > 0) append(" · ${cost.formatCost()}")
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
            val width = (size.width * animatedFraction).coerceAtLeast(size.height)
            val radius = CornerRadius(minOf(4.dp.toPx(), size.height / 2))
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0f,
                        top = 0f,
                        right = width,
                        bottom = size.height,
                        topLeftCornerRadius = CornerRadius.Zero,
                        bottomLeftCornerRadius = CornerRadius.Zero,
                        topRightCornerRadius = radius,
                        bottomRightCornerRadius = radius,
                    ),
                )
            }
            drawPath(path, barColor)
        }
    }
}

@Composable
internal fun sourceLabel(source: String): String {
    val usageSource = UsageSource.entries.find { it.name == source } ?: return source
    return stringResource(
        when (usageSource) {
            UsageSource.CHAT -> R.string.stats_page_source_chat
            UsageSource.COMPRESSION -> R.string.stats_page_source_compression
            UsageSource.TITLE -> R.string.stats_page_source_title
            UsageSource.SUGGESTION -> R.string.stats_page_source_suggestion
            UsageSource.TRANSLATION -> R.string.stats_page_source_translation
            UsageSource.MEMORY -> R.string.stats_page_source_memory
            UsageSource.OCR -> R.string.stats_page_source_ocr
            UsageSource.TOOL_APPROVAL -> R.string.stats_page_source_tool_approval
        },
    )
}

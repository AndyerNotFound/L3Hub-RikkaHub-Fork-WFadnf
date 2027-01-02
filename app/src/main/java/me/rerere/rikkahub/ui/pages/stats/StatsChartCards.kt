package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.time.Duration
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.motionColorAsState
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.formatCost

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
    val colors = MaterialTheme.colorScheme
    val gap = 2.dp
    val position by animateFloatAsState(
        targetValue = options.indexOf(selected).toFloat(),
        animationSpec = rememberSlideSpec(),
        label = "statsModeIndicator",
    )
    Surface(
        shape = CircleShape,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        // 按较宽的标签等分，不让可点击 Surface 的 48dp 最小布局高度撑开胶囊。
        Row(
            modifier = Modifier
                .padding(2.dp)
                .width(IntrinsicSize.Max)
                .selectableGroup()
                .drawBehind {
                    val gapPx = gap.roundToPx()
                    val step = (size.width + gapPx) / options.size
                    val index = if (layoutDirection == LayoutDirection.Rtl) options.lastIndex - position else position
                    drawRoundRect(
                        color = colors.secondaryContainer,
                        topLeft = Offset(step * index, 0f),
                        size = Size(step - gapPx, size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                },
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { option ->
                val active = option == selected
                val textColor by motionColorAsState(
                    targetValue = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    label = "statsModeLabel",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .sizeIn(minWidth = 48.dp, minHeight = 28.dp)
                        .clip(CircleShape)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(option) })
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 只按图表模式切换，日期和用量变化仍由当前图表原地刷新。 */
@Composable
private fun <T : Enum<T>> StatsChartSlide(mode: T, content: @Composable (T) -> Unit) {
    val slideSpec = rememberSlideSpec<IntOffset>()
    val sizeSpec = rememberSlideSpec<IntSize>()
    AnimatedContent(
        targetState = mode,
        modifier = Modifier.fillMaxWidth(),
        transitionSpec = {
            val direction = if (targetState > initialState) SlideDirection.Start else SlideDirection.End
            (slideIntoContainer(direction, slideSpec) togetherWith slideOutOfContainer(direction, slideSpec))
                .using(SizeTransform(clip = true) { _, _ -> sizeSpec })
        },
        label = "statsChartSlide",
    ) { current ->
        content(current)
    }
}

@Composable
internal fun UsageTrendCard(usage: UsageStats) {
    var mode by rememberSaveable { mutableStateOf(StatsChartMode.BAR) }
    var selectedIndex by rememberSaveable(
        usage.range,
        usage.points.first().start,
        usage.points.last().endExclusive,
    ) { mutableStateOf<Int?>(null) }
    val selected = selectedIndex?.let { usage.points.getOrNull(it) }
    val first = usage.points.first()
    val duration = Duration.between(first.start, first.endExclusive)
    val hours = duration.toHours().toInt()
    val interval = if (duration == Duration.ofHours(hours.toLong())) {
        pluralStringResource(R.plurals.provider_guard_duration_hours, hours, hours)
    } else {
        // 夏令时切换日均分后不是整小时，不能把 57 分 30 秒显示成 0 小时。
        "%02d:%02d:%02d".format(hours, duration.toMinutes() % 60, duration.seconds % 60)
    }

    StatsSectionCard(
        title = stringResource(R.string.stats_page_trend_title),
        subtitle = "${usage.points.size} × $interval",
        trailing = {
            StatsModeSwitch(
                options = StatsChartMode.entries,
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
            label = selected?.intervalLabel()
                ?: stringResource(R.string.stats_page_usage_period_total),
            promptTokens = selected?.promptTokens ?: usage.totals.promptTokens,
            cachedTokens = selected?.cachedTokens ?: usage.totals.cachedTokens,
            completionTokens = selected?.completionTokens ?: usage.totals.completionTokens,
            cost = selected?.cost ?: usage.totalCost,
        )
        StatsChartSlide(mode) { current ->
            if (current == StatsChartMode.BAR) {
                UsageColumnChart(
                    points = usage.points,
                    selectedIndex = selectedIndex,
                    onSelect = { index -> selectedIndex = index.takeIf { it != selectedIndex } },
                )
            } else {
                UsageLineChart(
                    points = usage.points,
                    selectedIndex = selectedIndex,
                    onSelect = { index -> selectedIndex = index.takeIf { it != selectedIndex } },
                )
            }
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
private fun rememberTrendLabels(points: List<UsagePoint>, measurer: TextMeasurer, style: TextStyle) =
    remember(points, measurer, style) {
        trendAxisLabels(points).map { (index, text) -> index to measurer.measure(text, style) }
    }

private fun DrawScope.drawTrendLabels(labels: List<Pair<Int, TextLayoutResult>>, plotLeft: Float, slot: Float) {
    // 跨天标签更宽，窄屏优先保留首尾，避免中间标签覆盖它们。
    val available = size.width - plotLeft
    val gap = 6.dp.toPx()
    val lastWidth = labels.lastOrNull()?.second?.size?.width ?: return
    var nextLeft = plotLeft
    labels.forEachIndexed { i, (index, label) ->
        val width = label.size.width
        if (width > available) return@forEachIndexed
        val center = plotLeft + slot * (index + 0.5f)
        val x = (center - width / 2f).coerceIn(plotLeft, size.width - width)
        if (x < nextLeft || (i in 1 until labels.lastIndex && x + width + gap > size.width - lastWidth)) {
            return@forEachIndexed
        }
        drawText(label, topLeft = Offset(x, size.height - label.size.height))
        nextLeft = x + width + gap
    }
}

@Composable
private fun Modifier.trendSelection(count: Int, axisWidth: Float, onSelect: (Int) -> Unit): Modifier {
    // 切换日期后点数不变，已启动的手势协程也必须使用新范围的选中状态。
    val select by rememberUpdatedState(onSelect)
    return pointerInput(count, axisWidth) {
        detectTapGestures { offset ->
            val left = axisWidth + 8.dp.toPx()
            if (count == 0 || size.width <= left || offset.x < left) return@detectTapGestures
            val slot = (size.width - left) / count
            select(((offset.x - left) / slot).toInt().coerceIn(0, count - 1))
        }
    }
}

@Composable
private fun UsageColumnChart(
    points: List<UsagePoint>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val axisMax = remember(points) {
        niceCeil(points.maxOfOrNull { it.totalTokens } ?: 0L).coerceAtLeast(2L)
    }
    val yLabels = remember(axisMax, labelStyle, binaryUnits) {
        listOf(axisMax, axisMax / 2, 0L).map { textMeasurer.measure(formatAxis(it, binaryUnits), labelStyle) }
    }
    val xLabels = rememberTrendLabels(points, textMeasurer, labelStyle)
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
            .trendSelection(points.size, axisWidth, onSelect),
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

        if (points.isEmpty() || plotWidth <= 0f) return@Canvas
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

        drawTrendLabels(xLabels, plotLeft, slot)
    }
}

/** 等距节点的单调三次插值。拐点和平台切线置零，其余取相邻斜率的调和平均，避免画出虚假的峰谷。 */
internal class UsageCurve(val values: FloatArray) {
    private val slopes = FloatArray(values.size) { index ->
        when {
            values.size < 2 -> 0f
            index == 0 -> values[1] - values[0]
            index == values.lastIndex -> values[index] - values[index - 1]
            else -> {
                val left = values[index] - values[index - 1]
                val right = values[index + 1] - values[index]
                if (left * right <= 0f) 0f else 2f * left * right / (left + right)
            }
        }
    }

    fun outgoing(index: Int) = values[index] + slopes[index] / 3f
    fun incoming(index: Int) = values[index] - slopes[index] / 3f
}

/** OpenAGW 双线趋势：输入 primary、输出 tertiary，点按位置同样驱动上方读数行。 */
@Composable
private fun UsageLineChart(
    points: List<UsagePoint>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val axisMax = remember(points) {
        niceCeil(points.maxOfOrNull { maxOf(it.promptTokens, it.completionTokens) } ?: 0L).coerceAtLeast(2L)
    }
    val yLabels = remember(axisMax, labelStyle, binaryUnits) {
        listOf(axisMax, axisMax / 2, 0L).map { textMeasurer.measure(formatAxis(it, binaryUnits), labelStyle) }
    }
    val xLabels = rememberTrendLabels(points, textMeasurer, labelStyle)
    val axisWidth = (yLabels.maxOfOrNull { it.size.width } ?: 0).toFloat()
    val input = remember(points) { UsageCurve(FloatArray(points.size) { points[it].promptTokens.toFloat() }) }
    val output = remember(points) { UsageCurve(FloatArray(points.size) { points[it].completionTokens.toFloat() }) }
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
                .trendSelection(points.size, axisWidth, onSelect),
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
            if (points.isEmpty() || plotWidth <= 0f) return@Canvas

            val slot = plotWidth / points.size
            fun xAt(index: Int) = plotLeft + slot * index + slot / 2f
            val scale = plotHeight * lineProgress.value / axisMax
            fun yAt(value: Float) = plotBottom - value * scale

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

            fun drawSeries(curve: UsageCurve, color: Color) {
                val path = Path()
                val handle = slot / 3f
                path.moveTo(xAt(0), yAt(curve.values[0]))
                for (i in 1 until curve.values.size) {
                    path.cubicTo(
                        xAt(i - 1) + handle, yAt(curve.outgoing(i - 1)),
                        xAt(i) - handle, yAt(curve.incoming(i)),
                        xAt(i), yAt(curve.values[i]),
                    )
                }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                curve.values.forEachIndexed { index, value ->
                    val selected = selectedIndex == null || selectedIndex == index
                    drawCircle(
                        color = color.copy(alpha = if (selected) 1f else 0.4f),
                        radius = (if (selectedIndex == index) 3.5.dp else 1.8.dp).toPx(),
                        center = Offset(xAt(index), yAt(value)),
                    )
                }
            }

            drawSeries(input, colorScheme.primary)
            drawSeries(output, colorScheme.tertiary)

            drawTrendLabels(xLabels, plotLeft, slot)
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
                options = BreakdownChartMode.entries,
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
        } else {
            StatsChartSlide(mode) { current ->
                if (current == BreakdownChartMode.BARS) {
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

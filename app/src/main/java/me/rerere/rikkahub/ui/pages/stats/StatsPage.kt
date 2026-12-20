package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Calendar03
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Download04
import me.rerere.hugeicons.stroke.Message01
import me.rerere.hugeicons.stroke.MoneyBag02
import me.rerere.hugeicons.stroke.PercentCircle
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.Upload02
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.ui.components.fab.FabStripHeight
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.style.Card
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.compactMagnitude
import me.rerere.rikkahub.utils.formatCost
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// 排行里单独列出的条目数，其余并成「其他」
private const val RANKING_LIMIT = 8

@Composable
fun StatsPage(vm: StatsVM = koinViewModel(), embedded: Boolean = false) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val range by vm.range.collectAsStateWithLifecycle()
    val customRange by vm.customRange.collectAsStateWithLifecycle()
    val usageLoading by vm.usageLoading.collectAsStateWithLifecycle()

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()
    var showExportDialog by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    fun export(pdf: Boolean) {
        showExportDialog = false
        if (exporting) return
        exporting = true
        scope.launch {
            runCatching {
                val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                withContext(Dispatchers.IO) {
                    if (pdf) exportStatsPdf(context, bitmap) else exportStatsImage(context, bitmap)
                }
            }.onSuccess { path ->
                toaster.show(
                    context.getString(R.string.stats_page_export_done, path),
                    type = ToastType.Success,
                )
            }.onFailure { error ->
                toaster.show(
                    context.getString(R.string.stats_page_export_failed, error.message ?: "unknown"),
                    type = ToastType.Error,
                )
            }
            exporting = false
        }
    }

    val content: @Composable (Modifier, Dp) -> Unit = { modifier, bottomInset ->
        StatsContent(
            stats = stats,
            usage = usage,
            range = range,
            customRange = customRange,
            usageLoading = usageLoading,
            onRangeChange = vm::setRange,
            onCustomRangeChange = vm::setCustomRange,
            graphicsLayer = graphicsLayer,
            bottomInset = bottomInset,
            modifier = modifier,
        )
    }
    if (embedded) {
        // 嵌在首页 Pager 里时也要让页面自己的底色铺到导航栏和 FAB 条后面，避免切换 tab 露出色带。
        Box(
            Modifier
                .fillMaxSize()
                .background(CustomColors.topBarColors.containerColor),
        ) {
            content(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), FabStripHeight)
        }
    } else {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.stats_page_title)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = CustomColors.topBarColors,
                    actions = {
                        IconButton(
                            onClick = { showExportDialog = true },
                            enabled = !stats.isLoading && !exporting,
                        ) {
                            if (exporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = HugeIcons.Download04,
                                    contentDescription = stringResource(R.string.stats_page_export),
                                )
                            }
                        }
                    },
                )
            },
            containerColor = CustomColors.topBarColors.containerColor,
        ) { padding ->
            content(
                Modifier.fillMaxSize().padding(padding.viewport),
                padding.clearance,
            )
        }
    }

    if (showExportDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.stats_page_export_title)) },
            text = {
                val dismissThen = rememberDialogDismiss()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { dismissThen { export(pdf = false) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.stats_page_export_image))
                    }
                    TextButton(
                        onClick = { dismissThen { export(pdf = true) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.stats_page_export_pdf))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { showExportDialog = false } }) {
                    Text(stringResource(R.string.stats_page_export_cancel))
                }
            },
        )
    }
}

@Composable
private fun StatsContent(
    stats: AppStats,
    usage: UsageStats?,
    range: UsageRange,
    customRange: ClosedRange<LocalDate>?,
    usageLoading: Boolean,
    onRangeChange: (UsageRange) -> Unit,
    onCustomRangeChange: (ClosedRange<LocalDate>) -> Unit,
    graphicsLayer: GraphicsLayer,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    graphicsLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(graphicsLayer)
                }
                .background(CustomColors.topBarColors.containerColor)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatsHeatmapCard(
                requestsPerDay = stats.requestsPerDay,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            StatsGrid(
                stats = stats,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            UsageHeader(
                range = range,
                customRange = customRange,
                loading = stats.isLoading || usageLoading,
                onRangeChange = onRangeChange,
                onCustomRangeChange = onCustomRangeChange,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp),
            )
            usage?.let { current ->
                UsageCards(
                    usage = current,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (bottomInset > 0.dp) {
                Spacer(Modifier.height(bottomInset))
            }
        }
    }
}

@Composable
private fun UsageCards(usage: UsageStats, modifier: Modifier = Modifier) {
    if (usage.totals.promptTokens + usage.totals.completionTokens == 0L) {
        EmptyUsageCard(modifier = modifier.padding(horizontal = 8.dp))
        return
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UsageTotalsGrid(usage = usage, modifier = Modifier.padding(horizontal = 8.dp))
        UsagePieCard(models = usage.models, modifier = Modifier.padding(horizontal = 8.dp))
        UsageTrendCard(usage = usage, modifier = Modifier.padding(horizontal = 8.dp))
        val unknownModel = stringResource(R.string.stats_page_unknown_model)
        RankingCard(
            title = stringResource(R.string.stats_page_by_model),
            items = usage.models.map { model ->
                RankingItem(
                    label = model.name ?: unknownModel,
                    tokens = model.totalTokens,
                    cost = model.cost,
                )
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        RankingCard(
            title = stringResource(R.string.stats_page_by_source),
            items = usage.sources.map { source ->
                RankingItem(
                    label = sourceLabel(source.source),
                    tokens = source.totalTokens,
                    cost = source.cost,
                )
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun StatsGrid(stats: AppStats, modifier: Modifier = Modifier) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val countFormat: (Float) -> String = { value -> formatCount(value.toLong(), binaryUnits) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.ChartColumn,
                label = stringResource(R.string.stats_page_total_conversations),
                value = formatCount(stats.totalConversations.toLong(), binaryUnits),
                counterValue = stats.totalConversations.toFloat(),
                counterFormat = countFormat,
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Message01,
                label = stringResource(R.string.stats_page_total_messages),
                value = formatCount(stats.totalMessages.toLong(), binaryUnits),
                counterValue = stats.totalMessages.toFloat(),
                counterFormat = countFormat,
            )
        }
        StatCard(
            modifier = Modifier.fillMaxWidth(),
            icon = HugeIcons.Rocket01,
            label = stringResource(R.string.stats_page_launch_count),
            value = formatCount(stats.launchCount.toLong(), binaryUnits),
            counterValue = stats.launchCount.toFloat(),
            counterFormat = countFormat,
        )
    }
}

// 时间范围放在所有用量卡片上方，只有这一处筛选
@Composable
private fun UsageHeader(
    range: UsageRange,
    customRange: ClosedRange<LocalDate>?,
    loading: Boolean,
    onRangeChange: (UsageRange) -> Unit,
    onCustomRangeChange: (ClosedRange<LocalDate>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.stats_page_usage_title),
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { showDatePicker = true }) {
                Icon(
                    imageVector = HugeIcons.Calendar03,
                    contentDescription = stringResource(R.string.stats_page_range_custom),
                )
            }
        }
        ConnectedChoiceButtons(
            options = UsageRange.entries,
            selected = if (customRange == null) range else null,
            onSelect = onRangeChange,
        ) { option, selected ->
            ConnectedChoiceLabel(
                text = stringResource(
                    when (option) {
                        UsageRange.DAY -> R.string.stats_page_range_1d
                        UsageRange.WEEK -> R.string.stats_page_range_7d
                        UsageRange.MONTH -> R.string.stats_page_range_30d
                        UsageRange.ALL -> R.string.stats_page_range_all
                    }
                ),
                selected = selected,
            )
        }
        if (customRange != null) {
            AnimatedRefreshText(
                text = "${customRange.start.format(dateFormatter)} – " +
                    customRange.endInclusive.format(dateFormatter),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (loading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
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

@Composable
private fun EmptyUsageCard(modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Text(
            text = stringResource(R.string.stats_page_no_usage),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
    }
}

@Composable
private fun UsageTotalsGrid(usage: UsageStats, modifier: Modifier = Modifier) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val totals = usage.totals
    val tokenFormat: (Float) -> String = { value -> formatTokens(value.toLong(), binaryUnits) }
    val costFormat: (Float) -> String = { value -> value.toDouble().formatCost() }
    val hitRate = if (totals.promptTokens > 0) {
        totals.cachedTokens * 100.0 / totals.promptTokens
    } else {
        null
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatCard(
            modifier = Modifier.fillMaxWidth(),
            icon = HugeIcons.MoneyBag02,
            label = stringResource(R.string.stats_page_total_cost),
            value = if (usage.hasPricing) usage.totalCost.formatCost() else "—",
            counterValue = if (usage.hasPricing) usage.totalCost.toFloat() else null,
            counterFormat = costFormat,
            hint = stringResource(
                if (usage.hasPricing) {
                    R.string.stats_page_cost_hint
                } else {
                    R.string.stats_page_cost_unset
                }
            ),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Upload02,
                label = stringResource(R.string.stats_page_input_tokens),
                value = formatTokens(totals.promptTokens, binaryUnits),
                counterValue = totals.promptTokens.toFloat(),
                counterFormat = tokenFormat,
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Download04,
                label = stringResource(R.string.stats_page_output_tokens),
                value = formatTokens(totals.completionTokens, binaryUnits),
                counterValue = totals.completionTokens.toFloat(),
                counterFormat = tokenFormat,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.Zap,
                label = stringResource(R.string.stats_page_cached_tokens),
                value = formatTokens(totals.cachedTokens, binaryUnits),
                counterValue = totals.cachedTokens.toFloat(),
                counterFormat = tokenFormat,
            )
            StatCard(
                modifier = Modifier.weight(1f),
                icon = HugeIcons.PercentCircle,
                label = stringResource(R.string.stats_page_cache_hit_rate),
                value = hitRate?.let { "%.1f%%".format(it) } ?: "-",
                counterValue = hitRate?.toFloat(),
                counterFormat = { "%.1f%%".format(it) },
            )
        }
    }
}

/**
 * 每天（全部范围时每月）的总用量柱状图，点一根柱子在上方查看那天的输入、缓存和输出。
 *
 * 只用一种颜色：主题色跟随壁纸变化，没法保证两个角色色在所有主题下都能分清，明细交给读数行。
 */
@Composable
private fun UsageTrendCard(usage: UsageStats, modifier: Modifier = Modifier) {
    var selectedIndex by rememberSaveable(
        usage.range,
        usage.points.firstOrNull()?.date,
        usage.points.lastOrNull()?.date,
    ) { mutableStateOf<Int?>(null) }
    val selected = selectedIndex?.let { usage.points.getOrNull(it) }
    val dateFormatter = remember(usage.byMonth) {
        if (usage.byMonth) {
            DateTimeFormatter.ofPattern("yyyy-MM")
        } else {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        }
    }

    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(
                    if (usage.byMonth) R.string.stats_page_usage_monthly else R.string.stats_page_usage_daily
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            UsageReadout(
                label = selected?.date?.format(dateFormatter)
                    ?: stringResource(R.string.stats_page_usage_period_total),
                promptTokens = selected?.promptTokens ?: usage.totals.promptTokens,
                cachedTokens = selected?.cachedTokens ?: usage.totals.cachedTokens,
                completionTokens = selected?.completionTokens ?: usage.totals.completionTokens,
                cost = selected?.cost ?: usage.totalCost,
            )
            UsageColumnChart(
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
            format = { formatTokens(it.toLong(), binaryUnits) },
            style = MaterialTheme.typography.headlineSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                inputLabel to promptTokens,
                cachedLabel to cachedTokens,
                outputLabel to completionTokens,
            ).forEach { (itemLabel, tokens) ->
                AnimatedCounterText(
                    value = tokens.toFloat(),
                    format = { "${itemLabel} ${formatTokens(it.toLong(), binaryUnits)}" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (cost > 0) {
                AnimatedCounterText(
                    value = cost.toFloat(),
                    format = { "$costLabel ${it.toDouble().formatCost()}" },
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

        // 三条水平参考线：最大值、一半、0，细线、不抢数据的戏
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
        // 柱宽最多 24dp，相邻柱子之间留 2dp 空隙；90 天这种密集的范围空隙按比例缩小，柱子才不会细成线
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
            // 顶端圆角，贴着基线的一端保持方角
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
                    )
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

/** 单色横向条形排行，条长按第一名缩放，右侧标出用量和占比 */
@Composable
private fun UsagePieCard(models: List<ModelUsageItem>, modifier: Modifier = Modifier) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val otherLabel = stringResource(R.string.stats_page_other)
    val unknownLabel = stringResource(R.string.stats_page_unknown_model)
    val rows = remember(models, otherLabel, unknownLabel) {
        val sorted = models
            .map { (it.name ?: unknownLabel) to it.totalTokens }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
        if (sorted.size <= RANKING_LIMIT) {
            sorted
        } else {
            sorted.take(RANKING_LIMIT - 1) + (otherLabel to sorted.drop(RANKING_LIMIT - 1).sumOf { it.second })
        }
    }
    if (rows.isEmpty()) return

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

    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.stats_page_token_distribution),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier.size(132.dp),
                    contentAlignment = Alignment.Center,
                ) {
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
                                    style = Stroke(width = stroke, cap = StrokeCap.Butt),
                                )
                            }
                            start += sweep
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AnimatedCounterText(
                            value = total.toFloat(),
                            format = { formatTokens(it.toLong(), binaryUnits) },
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
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(colors[index % colors.size]),
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            AnimatedCounterText(
                                value = tokens * 100f / total,
                                format = { "%.0f%%".format(it) },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class RankingItem(
    val label: String,
    val tokens: Long,
    val cost: Double = 0.0,
)

@Composable
private fun RankingCard(title: String, items: List<RankingItem>, modifier: Modifier = Modifier) {
    val otherLabel = stringResource(R.string.stats_page_other)
    val rows = remember(items, otherLabel) {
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
    if (rows.isEmpty()) return
    val total = rows.sumOf { it.tokens }
    val max = rows.maxOf { it.tokens }

    Card(modifier = modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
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
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val width = (size.width * animatedFraction).coerceAtLeast(size.height)
            val radius = CornerRadius(minOf(4.dp.toPx(), size.height / 2))
            // 起点贴着左侧基线保持方角，末端圆角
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
                    )
                )
            }
            drawPath(path, barColor)
        }
    }
}

@Composable
private fun sourceLabel(source: String): String {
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
        }
    )
}

@Composable
private fun StatCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    counterValue: Float? = null,
    counterFormat: ((Float) -> String)? = null,
    hint: String? = null,
) {
    Card(modifier = modifier, colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            if (counterValue != null && counterFormat != null) {
                AnimatedCounterText(
                    value = counterValue,
                    format = counterFormat,
                    style = MaterialTheme.typography.headlineSmall,
                )
            } else {
                AnimatedRefreshText(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }
        }
    }
}

// 坐标轴上限取 (1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10) × 10^n 里不小于最大值的那个，刻度整齐又不会空出太多
private fun niceCeil(value: Long): Long {
    if (value <= 0) return 0
    var magnitude = 1L
    while (magnitude * 10 <= value) magnitude *= 10
    return listOf(10L, 15L, 20L, 25L, 30L, 40L, 50L, 60L, 80L, 100L)
        .map { it * magnitude / 10 }
        .first { it >= value }
}

// 刻度用的紧凑数字，去掉末尾多余的 0（500K、2.5M 而不是 500.0K、2.50M）
private fun formatAxis(count: Long, binary: Boolean): String {
    val (value, unit) = compactMagnitude(count, binary) ?: (count.toDouble() to "")
    return BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + unit
}

private fun formatCount(count: Long, binary: Boolean): String =
    compactMagnitude(count, binary)?.let { (value, unit) -> "%.1f%s".format(value, unit) }
        ?: count.toString()

private fun formatTokens(count: Long, binary: Boolean): String =
    compactMagnitude(count, binary)?.let { (value, unit) ->
        // 千位保留一位，更大的量级保留两位，和原来的阅读精度一致
        val digits = if (unit == "K" || unit == "Ki") 1 else 2
        "%.${digits}f%s".format(value, unit)
    } ?: count.toString()

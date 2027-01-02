package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import me.rerere.rikkahub.ui.components.dock.HomeDockClearance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Download04
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.dock.DockAction
import me.rerere.rikkahub.ui.components.dock.PageDockClearance
import me.rerere.rikkahub.ui.components.dock.ProvidePageDock
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.home.HomeHeaderScrim
import me.rerere.rikkahub.ui.pages.home.HomeTabHeader
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPaddingValue
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import androidx.compose.runtime.getValue

@Composable
fun StatsPage(
    vm: StatsVM = koinViewModel(),
    embedded: Boolean = false,
    exportController: StatsExportController = rememberStatsExportController(),
) {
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
    val pageBackground = LocalUiSlots.current.pageBackground

    fun export(pdf: Boolean) {
        exportController.dismissDialog()
        if (exportController.exporting) return
        exportController.exporting = true
        scope.launch {
            runCatching {
                val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                check(bitmap.width > 0 && bitmap.height > 0) { "stats snapshot is empty" }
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
            exportController.exporting = false
        }
    }

    LaunchedEffect(exportController.pendingFormat) {
        when (exportController.takePendingFormat()) {
            StatsExportFormat.Image -> export(pdf = false)
            StatsExportFormat.Pdf -> export(pdf = true)
            null -> Unit
        }
    }

    val content: @Composable (topInset: Dp, bottomInset: Dp) -> Unit = { topInset, bottomInset ->
        StatsContent(
            stats = stats,
            usage = usage,
            range = range,
            customRange = customRange,
            usageLoading = usageLoading,
            onRangeChange = vm::setRange,
            onCustomRangeChange = vm::setCustomRange,
            graphicsLayer = graphicsLayer,
            exportBackground = pageBackground,
            topInset = topInset,
            bottomInset = bottomInset,
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (!embedded) {
        // 内嵌统计由首页上行提供两种导出操作。
        ProvidePageDock(
            primary = DockAction(
                icon = HugeIcons.Download04,
                label = stringResource(R.string.stats_page_export),
                loading = exportController.exporting,
                onClick = exportController::requestExport,
            ),
        )
    }

    if (embedded) {
        // 复用会话页外壳：固定紧凑页头、透明 Scaffold、顶部同色渐隐遮罩，底色由 HomePage 统一绘制。
        Scaffold(
            fabClearance = HomeDockClearance,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            topBar = {
                HomeTabHeader(
                    title = stringResource(R.string.stats_page_title),
                    modifier = Modifier.statusBarsPadding(),
                )
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                content(
                    innerPadding.calculateTopPadding(),
                    innerPadding.calculateBottomPadding(),
                )
                HomeHeaderScrim(
                    color = pageBackground,
                    height = innerPadding.calculateTopPadding() + 12.dp,
                )
            }
        }
    } else {
        Scaffold(
            fabClearance = PageDockClearance,
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.stats_page_title)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = CustomColors.topBarColors,
                )
            },
            containerColor = pageBackground,
        ) { padding ->
            content(
                padding.calculateTopPadding(),
                padding.calculateBottomPadding(),
            )
        }
    }

    if (exportController.dialogVisible) {
        AnimatedAlertDialog(
            onDismissRequest = exportController::dismissDialog,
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
                TextButton(onClick = { dismissThen { exportController.dismissDialog() } }) {
                    Text(stringResource(R.string.stats_page_export_cancel))
                }
            },
        )
    }
}

/** 保留完整可滚动 Column 作为导出录制层，长图导出包含全部六张卡而不是只截当前视口。 */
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
    exportBackground: Color,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = adaptiveHorizontalPaddingValue(16.dp)
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(topInset))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    graphicsLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(graphicsLayer)
                }
                .background(exportBackground)
                .padding(horizontal = horizontalPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatsOverviewCard(stats = stats)
            UsageSummaryCard(
                usage = usage,
                range = range,
                customRange = customRange,
                loading = stats.isLoading || usageLoading,
                onRangeChange = onRangeChange,
                onCustomRangeChange = onCustomRangeChange,
            )
            usage?.let { current ->
                val unknownModel = stringResource(R.string.stats_page_unknown_model)
                UsageTrendCard(usage = current)
                UsageBreakdownCard(
                    title = stringResource(R.string.stats_page_by_model),
                    items = current.models.map { model ->
                        RankingItem(
                            label = model.name ?: unknownModel,
                            tokens = model.totalTokens,
                            cost = model.cost,
                        )
                    },
                )
                UsageBreakdownCard(
                    title = stringResource(R.string.stats_page_by_source),
                    items = current.sources.map { source ->
                        RankingItem(
                            label = sourceLabel(source.source),
                            tokens = source.totalTokens,
                            cost = source.cost,
                        )
                    },
                )
            }
            StatsHeatmapCard(requestsPerDay = stats.requestsPerDay)
        }
        Spacer(Modifier.height(bottomInset))
    }
}

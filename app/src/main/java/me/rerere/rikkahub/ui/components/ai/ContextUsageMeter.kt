package me.rerere.rikkahub.ui.components.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
import me.rerere.rikkahub.data.model.contextUsageFraction
import me.rerere.rikkahub.data.model.contextUsagePercent
import me.rerere.rikkahub.ui.activity.ContainerSnapshot
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.LocalStatsLauncher
import me.rerere.rikkahub.ui.components.message.NerdStats
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalUiSlots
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
    val onMap: () -> Unit = {},
    val onTree: () -> Unit = {},
    val output: Int? = null,
    val outputLimit: Int = 0,
) {
    // 两条水位都取同一次请求，不能用会话累计值，也不互相借用上限。
    val fraction = input?.takeIf { limit > 0 }?.let { contextUsageFraction(it, limit) }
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

private val UsageHitShape = RoundedCornerShape(16.dp)

// 两侧各自向 FAB 对齐。外层分配空间，只有包住文字的内层才接收点击。
private fun Modifier.usageTarget() = widthIn(min = 48.dp).height(56.dp).clip(UsageHitShape)

/**
 * FAB 左右两块读数：左边是会话中有效步骤的平均性能，右边是上下文占用和会话累计的
 * 输入 / 缓存 / 输出 token。保留透明底色，按压反馈与长按转场共用圆角。
 */
@Composable
internal fun ContextUsageMeter(data: FabUsage, interactive: Boolean) {
    val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val accent = data.accent()
    val display = LocalSettings.current.displaySetting
    val binaryUnits = display.binaryUnits
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            val performance = data.stats?.takeIf {
                data.showSpeed || it.avgTtftMillis != null || (data.detailed && it.avgLatencyMillis != null)
            }
            // 读数出现或消失时淡入淡出，增减行时平滑调整尺寸。流式数字刷新不反复启动动画。
            UsageLines(performance, Alignment.CenterEnd) { stats ->
                if (stats != null) {
                    UsagePanel(Modifier, interactive && performance != null, data.onShowUsage) {
                        Column(
                            modifier = Modifier.animateContentSize(rememberFixedSpec(170), alignment = Alignment.CenterEnd),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (data.showSpeed) {
                                Text(stats.tps?.let { "%.1f tok/s".format(it) } ?: "— tok/s",
                                    style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            stats.avgTtftMillis?.let {
                                Text("TTFT ${it}ms", style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (data.detailed) stats.avgLatencyMillis?.let {
                                Text("AVG ${it}ms", style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(80.dp))
        val hit = if (interactive) Modifier.combinedClickable(
            role = Role.Button,
            onClick = data.onMap,
            onClickLabel = stringResource(R.string.chat_page_conversation_map),
            onLongClickLabel = stringResource(R.string.chat_task_tree_button),
            onLongClick = data.onTree,
        ) else Modifier
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Column(
                modifier = Modifier.usageTarget().then(hit).padding(horizontal = 8.dp)
                    .animateContentSize(rememberFixedSpec(170), alignment = Alignment.CenterStart),
                verticalArrangement = Arrangement.Center,
            ) {
                val input = data.input
                if (input != null && data.limit > 0) {
                    val percent = contextUsagePercent(input, data.limit)
                    Text(
                        text = "${stringResource(R.string.chat_message_usage_input)} $percent% · " +
                            "${formatUsageNumber(input, display.usageNumberFormat, binaryUnits)} / " +
                            formatUsageNumber(data.limit, display.usageNumberFormat, binaryUnits),
                        color = accent,
                        style = style,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                UsageLines(data.stats, Alignment.CenterStart) { stats ->
                    Column {
                        if (stats != null) {
                            Text(
                                text = "${stringResource(R.string.chat_message_usage_input)} " +
                                    "${formatUsageNumber(stats.total.promptTokens, display.usageNumberFormat, binaryUnits)} · " +
                                    "${stringResource(R.string.chat_message_usage_cached)} " +
                                    formatUsageNumber(stats.total.cachedTokens, display.usageNumberFormat, binaryUnits),
                                style = style,
                                maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${stringResource(R.string.chat_message_usage_output)} " +
                                    "${formatUsageNumber(stats.total.completionTokens, display.usageNumberFormat, binaryUnits)} · " +
                                    "${stringResource(R.string.chat_message_usage_total)} " +
                                    formatUsageNumber(stats.total.promptTokens + stats.total.completionTokens, display.usageNumberFormat, binaryUnits),
                                style = style,
                                maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(stringResource(R.string.chat_page_conversation_map), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.chat_task_tree_button), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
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

/** 跟随「用量数字格式」设置：完整=原样整数，简要=紧凑量级，自动=在这个半宽读数区按简要显示。 */
private fun formatUsageNumber(count: Int, format: UsageNumberFormat, binary: Boolean): String =
    if (format == UsageNumberFormat.FULL) {
        count.toString()
    } else {
        compactMagnitude(count.toLong(), binary)?.let { (value, unit) -> "%.1f%s".format(value, unit) }
            ?: count.toString()
    }

@Composable
private fun UsagePanel(
    modifier: Modifier,
    interactive: Boolean,
    onShowUsage: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = UsageHitShape
    val source = remember { ContainerSource(shape) }
    val launch = LocalStatsLauncher.current
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val slots = LocalUiSlots.current
    val opaqueColor = slots.topBar.toArgb()
    var capturing by remember { mutableStateOf(false) }
    // 长按进入统计页：快照底色直接取统计页的页面底色，展开时不会换一次底色。
    val onLongClick: (() -> Unit)? = launch?.let { showStats ->
        {
            if (!capturing) {
                val bounds = source.bounds()
                if (bounds == null) {
                    showStats(source)
                } else {
                    capturing = true
                    scope.launch {
                        try {
                            val image = try {
                                layer.toImageBitmap().asAndroidBitmap()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: RuntimeException) {
                                null
                            }
                            showStats(ContainerSource(shape, opaqueSnapshot(bounds, image, opaqueColor)))
                        } finally {
                            capturing = false
                        }
                    }
                }
            }
        }
    }
    val hit = if (interactive) Modifier.combinedClickable(
        role = Role.Button,
        onClick = onShowUsage,
        onLongClickLabel = stringResource(R.string.stats_page_title),
        onLongClick = onLongClick,
    ) else Modifier
    Column(
        modifier = modifier.usageTarget().then(source.modifier)
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }.then(hit).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Center,
    ) { content() }
}

private fun opaqueSnapshot(bounds: Rect, image: Bitmap?, color: Int): ContainerSnapshot {
    val output = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(color)
    image?.let { source ->
        val drawable = if (source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }
        if (drawable != null) {
            canvas.drawBitmap(drawable, null, Rect(0, 0, output.width, output.height), null)
        }
    }
    return ContainerSnapshot(bounds, output)
}

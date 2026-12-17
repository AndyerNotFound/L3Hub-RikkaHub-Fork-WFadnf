package me.rerere.rikkahub.ui.components.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
import me.rerere.rikkahub.data.model.contextUsageFraction
import me.rerere.rikkahub.ui.activity.ContainerSnapshot
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.LocalStatsLauncher
import me.rerere.rikkahub.ui.components.message.NerdStats
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalUiSlots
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
) {
    val fraction = input?.let { contextUsageFraction(it, limit) }
}

@Composable
internal fun FabUsage.accent(): androidx.compose.ui.graphics.Color {
    val level = fraction ?: 0f
    val colors = MaterialTheme.colorScheme
    return when {
        level >= 0.95f -> colors.error
        level >= 0.80f -> colors.tertiary
        else -> colors.primary
    }
}

/**
 * FAB 左右两块读数：左边是这一轮生成的性能，右边是上下文占用和会话累计的
 * 输入 / 缓存 / 输出 token。两块都直接用文字，不套底框、不加圆角。
 */
@Composable
internal fun ContextUsageMeter(data: FabUsage, interactive: Boolean) {
    val stats = data.stats
    val style = MaterialTheme.typography.labelSmall
    val accent = data.accent()
    val display = LocalSettings.current.displaySetting
    val binaryUnits = display.binaryUnits
    val pageBg = LocalUiSlots.current.pageBackground
    // 底部渐变遮罩：读数压在内容上也能看清，不用再套半透明底板
    Box(
        Modifier.fillMaxWidth().background(
            Brush.verticalGradient(listOf(pageBg.copy(alpha = 0f), pageBg.copy(alpha = 0.92f)))
        )
    ) {
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        UsagePanel(Modifier.weight(1f), interactive, data.onShowUsage) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center,
            ) {
                if (stats != null) {
                    if (data.showSpeed) {
                        val speed = stats.tps ?: stats.durationMillis?.takeIf { it > 0 }?.let {
                            stats.total.completionTokens * 1000f / it
                        }
                        Text(speed?.let { "%.1f tok/s".format(it) } ?: "— tok/s", style = style, maxLines = 1)
                    }
                    stats.avgTtftMillis?.let { Text("TTFT ${it}ms", style = style, maxLines = 1) }
                    if (data.detailed) stats.avgLatencyMillis?.let { Text("AVG ${it}ms", style = style, maxLines = 1) }
                }
            }
        }
        Spacer(Modifier.width(80.dp))
        val hit = if (interactive) Modifier.combinedClickable(
            onClick = data.onMap,
            onClickLabel = stringResource(R.string.chat_page_conversation_map),
            onLongClickLabel = stringResource(R.string.chat_task_tree_button),
            onLongClick = data.onTree,
        ) else Modifier
        Column(
            modifier = Modifier.weight(1f).height(56.dp).then(hit),
            verticalArrangement = Arrangement.Center,
        ) {
            val fraction = data.fraction
            if (fraction != null) {
                Text(
                    text = "${stringResource(R.string.chat_message_usage_context)} ${(fraction * 100).toInt()}%" +
                        (data.input?.let {
                            " · ${formatUsageNumber(it, display.usageNumberFormat, binaryUnits)} / " +
                                formatUsageNumber(data.limit, display.usageNumberFormat, binaryUnits)
                        } ?: ""),
                    color = accent,
                    style = style,
                    maxLines = 1,
                )
            }
            if (stats != null) {
                Text(
                    text = "${stringResource(R.string.chat_message_usage_input)} " +
                        "${formatUsageNumber(stats.total.promptTokens, display.usageNumberFormat, binaryUnits)} · " +
                        "${stringResource(R.string.chat_message_usage_cached)} " +
                        formatUsageNumber(stats.total.cachedTokens, display.usageNumberFormat, binaryUnits),
                    style = style,
                    maxLines = 1,
                )
                Text(
                    text = "${stringResource(R.string.chat_message_usage_output)} " +
                        "${formatUsageNumber(stats.total.completionTokens, display.usageNumberFormat, binaryUnits)} · " +
                        "${stringResource(R.string.chat_message_usage_total)} " +
                        formatUsageNumber(stats.total.promptTokens + stats.total.completionTokens, display.usageNumberFormat, binaryUnits),
                    style = style,
                    maxLines = 1,
                )
            } else {
                Text(stringResource(R.string.chat_page_conversation_map), style = style, maxLines = 1)
                Text(stringResource(R.string.chat_task_tree_button), style = style, maxLines = 1)
            }
        }
    }
    }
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
    val shape = remember { RoundedCornerShape(8.dp) }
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
        onClick = onShowUsage,
        onLongClickLabel = stringResource(R.string.stats_page_title),
        onLongClick = onLongClick,
    ) else Modifier
    Column(
        modifier = modifier.height(56.dp).then(source.modifier)
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }.then(hit),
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

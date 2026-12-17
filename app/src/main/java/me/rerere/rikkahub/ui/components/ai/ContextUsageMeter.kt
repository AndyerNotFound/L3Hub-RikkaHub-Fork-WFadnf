package me.rerere.rikkahub.ui.components.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.ui.components.message.ChatMessageNerdLine
import androidx.compose.foundation.layout.height
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.DEFAULT_MAX_OUTPUT_TOKENS
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.UsageNumberFormat
import me.rerere.rikkahub.data.model.contextUsageFraction
import me.rerere.rikkahub.data.model.isContextLimitReached
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.ContainerSnapshot
import me.rerere.rikkahub.ui.activity.LocalStatsLauncher
import me.rerere.rikkahub.ui.components.ui.CacheWaveProgressBar
import me.rerere.rikkahub.ui.components.ui.WaveProgressBar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.utils.formatNumber

private val MeterHeight = 56.dp

/** Only the tracks and values reserve the FAB footprint. The gauge remains in the underlay. */
@Composable
fun ContextUsageMeter(
    usage: TokenUsage?,
    maxTokens: Int,
    onShowUsage: () -> Unit,
    modifier: Modifier = Modifier,
    maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    running: Boolean = false,
    fabOverlap: Float = 0f,
    latestMessage: UIMessage? = null,
    statsMessages: List<UIMessage>? = null,
    detailed: Boolean = false,
    speedIndicator: (@Composable () -> Unit)? = null,
) {
    // 还没有拿到用量数据时不占位置：空会话和首轮生成完成前都不显示
    if (maxTokens <= 0 || usage == null) return
    val shape = remember { RoundedCornerShape(8.dp) }
    val source = remember { ContainerSource(shape) }
    val launch = LocalStatsLauncher.current
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val slots = LocalUiSlots.current
    val opaqueColor = slots.topBar.toArgb()
    var capturing by remember { mutableStateOf(false) }
    // 长按进入统计页的容器变换直接拿不透明底面渲染的快照，不跨窗口采样背景像素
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
    val warning = isContextLimitReached(usage?.promptTokens, maxTokens)
    val warningText = stringResource(R.string.chat_page_context_limit_reached)
    val overlap = fabOverlap.coerceIn(0f, 1f)
    Column(
        modifier.fillMaxWidth().then(source.modifier).clip(shape)
            .background(slots.scrim.copy(alpha = 0.16f))
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
            .combinedClickable(
                onClick = onShowUsage,
                onLongClickLabel = stringResource(R.string.stats_page_title),
                onLongClick = onLongClick,
            ),
    ) {
        if (detailed && latestMessage != null) {
            ChatMessageNerdLine(
                messages = statsMessages ?: listOf(latestMessage),
                modifier = Modifier.padding(end = 80.dp * overlap),
            )
        }
        Box(Modifier.fillMaxWidth().height(MeterHeight), contentAlignment = Alignment.CenterStart) {
            if (speedIndicator != null) {
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 25.dp * overlap)) { speedIndicator() }
            }
            val end = maxOf(80.dp * overlap, if (speedIndicator != null) 40.dp else 0.dp)
            Column(
                Modifier.fillMaxWidth().padding(end = end).padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                ContextMeterRow(
                    stringResource(R.string.chat_page_context_meter_input),
                    (usage?.promptTokens ?: 0).coerceAtLeast(0), maxTokens, running, overlap,
                    cachedTokens = (usage?.cachedTokens ?: 0).coerceAtLeast(0),
                )
                ContextMeterRow(
                    stringResource(R.string.chat_page_context_meter_output),
                    (usage?.completionTokens ?: 0).coerceAtLeast(0),
                    maxOutputTokens.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT_TOKENS, running, overlap,
                )
                if (warning) {
                    Text(warningText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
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

@Composable
private fun ContextMeterRow(
    label: String,
    used: Int,
    limit: Int,
    running: Boolean,
    overlap: Float,
    cachedTokens: Int? = null,
) {
    val fraction = contextUsageFraction(used, limit)
    val colors = MaterialTheme.colorScheme
    val color = when {
        fraction >= 1f -> colors.error
        fraction >= 0.8f -> colors.tertiary
        else -> colors.primary
    }
    val warnColor = colors.tertiary
    val cachedFraction = cachedTokens?.let {
        contextUsageFraction(it.coerceIn(0, used), limit).coerceAtMost(fraction)
    }
    val settings = LocalSettings.current.displaySetting
    val percent = "${(used.toDouble() * 100 / limit).roundToInt()}%"
    val description = "$label, $used / $limit · $percent"
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = description }) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val narrow = maxWidth < 235.dp * fontScale
        val compact = when (settings.usageNumberFormat) {
            UsageNumberFormat.FULL -> false
            UsageNumberFormat.COMPACT -> true
            UsageNumberFormat.AUTO -> narrow || overlap > 0f
        }
        fun number(n: Int) = if (compact) n.formatNumber(settings.binaryUnits) else n.toString()
        val value = when {
            maxWidth < 175.dp * fontScale -> percent
            overlap > 0f && compact -> "${number(used)} · $percent"
            else -> "${number(used)} / ${number(limit)} · $percent"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (overlap == 0f && !narrow) Text(label, Modifier.width(48.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            val trackColor = colors.onSurface.copy(alpha = 0.18f)
            if (cachedFraction != null) {
                CacheWaveProgressBar(
                    fraction = fraction,
                    cachedFraction = cachedFraction,
                    running = running,
                    modifier = Modifier.weight(1f),
                    cacheColor = color,
                    missColor = warnColor,
                    trackColor = trackColor,
                )
            } else {
                WaveProgressBar(fraction, running, Modifier.weight(1f), color, trackColor)
            }
            Text(value, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (fraction >= 0.8f) color else colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

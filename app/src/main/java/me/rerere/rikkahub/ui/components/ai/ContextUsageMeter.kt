package me.rerere.rikkahub.ui.components.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontFamily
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

/** 单卡上下文统计：直接展示当前上下文占用、最近一次输入/输出水位和会话累计。 */
@Composable
internal fun ContextUsageMeter(data: FabUsage, interactive: Boolean) {
    val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val mono = style.copy(fontFamily = FontFamily.Monospace)
    val accent = data.accent()
    val display = LocalSettings.current.displaySetting
    val binaryUnits = display.binaryUnits
    val slots = LocalUiSlots.current
    val source = remember { ContainerSource(RoundedCornerShape(16.dp)) }
    val launch = LocalStatsLauncher.current
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var capturing by remember { mutableStateOf(false) }
    val opaqueColor = slots.topBar.toArgb()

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
                            showStats(ContainerSource(RoundedCornerShape(16.dp), opaqueSnapshot(bounds, image, opaqueColor)))
                        } finally {
                            capturing = false
                        }
                    }
                }
            }
        }
    }
    val onShowUsage = data.onShowUsage
    val click = if (interactive) Modifier.combinedClickable(
        role = Role.Button,
        onClick = onShowUsage,
        onLongClickLabel = stringResource(R.string.stats_page_title),
        onLongClick = onLongClick,
    ) else Modifier
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(slots.topBar)
            .then(source.modifier)
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
            .then(click)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val percent = data.fraction?.let { contextUsagePercent(data.input ?: 0, data.limit) }
        if (data.showSpeed) {
            val stats = data.stats
            val speed = if (stats != null) stats.tps else null
            Text(
                text = speed?.let { "%.1f tok/s".format(it) } ?: "— tok/s",
                style = mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        val inputText = if (data.input != null && data.limit > 0) {
            "${formatUsageNumber(data.input, display.usageNumberFormat, binaryUnits)} / " +
                formatUsageNumber(data.limit, display.usageNumberFormat, binaryUnits)
        } else {
            stringResource(R.string.chat_message_usage_empty)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_message_usage_input),
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = inputText,
                style = mono,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (percent != null) {
                Text(
                    text = "$percent%",
                    style = mono,
                    color = accent,
                    maxLines = 1,
                )
            }
        }
        data.outputFraction?.let { output ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_message_usage_output),
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    text = "${formatUsageNumber(data.output ?: 0, display.usageNumberFormat, binaryUnits)} / " +
                        formatUsageNumber(data.outputLimit, display.usageNumberFormat, binaryUnits),
                    style = mono,
                    color = contextUsageColor(output),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = contextUsagePercent(data.output ?: 0, data.outputLimit).let { "$it%" },
                    style = mono,
                    color = contextUsageColor(output),
                    maxLines = 1,
                )
            }
        }
        UsageLines(data.stats, Alignment.CenterStart) { stats ->
            if (stats != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

/** 跟随「用量数字格式」设置：完整=原样整数，简要=紧凑量级，自动=在这个卡片宽度内按简要显示。 */
private fun formatUsageNumber(count: Int, format: UsageNumberFormat, binary: Boolean): String =
    if (format == UsageNumberFormat.FULL) {
        count.toString()
    } else {
        compactMagnitude(count.toLong(), binary)?.let { (value, unit) -> "%.1f%s".format(value, unit) }
            ?: count.toString()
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

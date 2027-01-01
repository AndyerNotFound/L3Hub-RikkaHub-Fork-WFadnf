package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.estimateTokens
import kotlin.math.cos
import kotlin.math.sin

private const val SAMPLE_INTERVAL_MS = 100L
private const val SPEED_WINDOW_MS = 2500L
private const val GAUGE_SWEEP = 270f
private const val GAUGE_START = 135f

internal data class GenerationSpeed(val live: Float = 0f, val peak: Float = 0f) {
    fun ratio(running: Boolean, average: Float?): Float {
        val speed = if (running) live else average ?: live
        // 历史会话没有本轮峰值时沿用旧表盘的 25% 余量。
        val scale = if (peak > 0f) maxOf(peak, speed) else speed * 1.25f
        return if (scale > 0f) (speed / scale).coerceIn(0f, 1f) else 0f
    }
}

/** 表针才用本轮滑窗估算；文字速度仍取有计时的步骤均值，不把工具返回算作模型输出。 */
@Composable
internal fun rememberGenerationSpeed(
    conversationState: State<Conversation>,
    generation: Job?,
): State<GenerationSpeed> = produceState(GenerationSpeed(), conversationState, generation) {
    if (generation == null) return@produceState
    value = GenerationSpeed()
    val samples = ArrayDeque<Pair<Long, Int>>()
    val start = System.nanoTime()
    var previous: UIMessage? = null
    var previousTokens = 0
    var generated = 0
    while (true) {
        val reply = conversationState.value.messageNodes.asReversed()
            .firstOrNull { it.currentMessage.role == MessageRole.ASSISTANT }?.currentMessage
        if (reply != null && reply !== previous) {
            val tokens = withContext(Dispatchers.Default) { reply.modelWrittenTokens() }
            // 第一帧只建基线。工具步骤追加新回复或覆盖旧回复时，已采到的增量不能倒退。
            if (samples.isNotEmpty()) {
                val base = if (reply.id == previous?.id) previousTokens else 0
                generated += (tokens - base).coerceAtLeast(0)
            }
            previous = reply
            previousTokens = tokens
        }
        val now = (System.nanoTime() - start) / 1_000_000
        samples.addLast(now to generated)
        while (samples.size > 2 && now - samples.first().first > SPEED_WINDOW_MS) samples.removeFirst()
        if (now >= SPEED_WINDOW_MS) {
            val (time, count) = samples.first()
            val live = (generated - count) * 1000f / (now - time).coerceAtLeast(1L)
            value = GenerationSpeed(live, maxOf(value.peak, live))
        }
        delay(SAMPLE_INTERVAL_MS)
    }
}

private fun UIMessage.modelWrittenTokens(): Int = parts.sumOf { part ->
    when (part) {
        is UIMessagePart.Text -> estimateTokens(part.text)
        is UIMessagePart.Reasoning -> estimateTokens(part.reasoning)
        is UIMessagePart.ToolCall -> estimateTokens(part.arguments)
        is UIMessagePart.Tool -> estimateTokens(part.input)
        is UIMessagePart.ServerTool -> estimateTokens(part.input?.toString().orEmpty())
        else -> 0
    }
}

/** 看板里的实时速度行：生成中走滑窗采样，空闲时表盘归零、文字留空占位。 */
@Composable
internal fun GenerationSpeedRow(speed: State<GenerationSpeed>, running: Boolean, average: Float? = null) {
    val value = speed.value
    val text = if (running) value.live else average ?: value.live
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TokenSpeedGauge(speed, running, average)
        Text(
            text = if (text > 0f) "%.1f tok/s".format(text) else "— tok/s",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun TokenSpeedGauge(generationSpeed: State<GenerationSpeed>?, running: Boolean, average: Float?) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier = Modifier.size(30.dp)) {
        val stroke = 2.5.dp.toPx()
        if (size.minDimension <= stroke) return@Canvas
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val arcTopLeft = Offset(stroke / 2f, stroke / 2f)
        val ratio = (generationSpeed?.value ?: GenerationSpeed()).ratio(running, average)

        drawArc(
            color = colors.primaryContainer,
            startAngle = GAUGE_START,
            sweepAngle = GAUGE_SWEEP,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        if (ratio > 0f) {
            drawArc(
                color = colors.primary,
                startAngle = GAUGE_START,
                sweepAngle = GAUGE_SWEEP * ratio,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }

        val center = Offset(size.width / 2f, size.height / 2f)
        val needleLength = size.minDimension / 2f - stroke - 1.5.dp.toPx()
        val angle = Math.toRadians((GAUGE_START + GAUGE_SWEEP * ratio).toDouble())
        drawLine(
            color = colors.onPrimaryContainer,
            start = center,
            end = center + Offset(
                x = (cos(angle) * needleLength).toFloat(),
                y = (sin(angle) * needleLength).toFloat(),
            ),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(color = colors.primary, radius = 1.4.dp.toPx(), center = center)
    }
}

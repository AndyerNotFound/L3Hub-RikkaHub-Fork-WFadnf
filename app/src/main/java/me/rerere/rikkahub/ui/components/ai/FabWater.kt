package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

// expansion 是 FAB → 输入栏的外壳进度，rows 是单行 → 双行的内部进度。
@Composable
internal fun Modifier.fabWater(data: FabUsage?, expansion: Float, expanded: Boolean): Modifier {
    val info = data ?: return this
    if (info.fraction == null && info.outputFraction == null) return this
    val rows = composerExpansionProgress(expanded)
    val level = animateFloatAsState(info.fraction ?: 0f, rememberFixedSpec(260), label = "inputLevel")
    val output = animateFloatAsState(info.outputFraction ?: 0f, rememberFixedSpec(260), label = "outputLevel")
    val inputColor = info.accent()
    val outputColor = MaterialTheme.colorScheme.tertiary
    val fabAlpha = (1f - 4f * expansion).coerceIn(0f, 1f)
    val barAlpha = ((expansion - 0.2f) / 0.8f).coerceIn(0f, 1f)
    val moving = info.running && LocalAnimationsEnabled.current && fabAlpha > 0f && info.fraction != null
    val phase = remember { Animatable(0f) }
    LaunchedEffect(moving) {
        if (moving) while (true) {
            phase.snapTo(0f)
            phase.animateTo(6.2831855f, tween(1450, easing = LinearEasing))
        }
    }
    val path = remember { Path() }
    return drawBehind {
        // 色块由外壳统一裁剪，不增加布局高度，也不覆盖输入文字和操作键。
        val split = size.height * 0.5f * rows.value
        if (split > 0f && info.outputFraction != null && barAlpha > 0f) {
            drawRect(
                color = outputColor.copy(alpha = 0.12f * barAlpha),
                size = Size(size.width * output.value, split),
            )
        }
        if (info.fraction == null) return@drawBehind
        if (barAlpha > 0f) {
            drawRect(
                color = inputColor.copy(alpha = (0.18f - 0.04f * rows.value) * barAlpha),
                topLeft = Offset(0f, split),
                size = Size(size.width * level.value, size.height - split),
            )
        }
        // 只有收成轮盘中心时才画原来的纵向波浪。
        if (fabAlpha == 0f || level.value <= 0f) return@drawBehind
        val baseline = size.height * (1f - level.value)
        val amplitude = if (moving) 2.dp.toPx() else 0f
        path.reset()
        path.moveTo(0f, size.height)
        for (i in 0..40) {
            val x = i / 40f
            path.lineTo(size.width * x, baseline + amplitude * sin(x * 9f + phase.value))
        }
        path.lineTo(size.width, size.height)
        path.close()
        drawPath(path, inputColor.copy(alpha = 0.42f * fabAlpha))
    }
}

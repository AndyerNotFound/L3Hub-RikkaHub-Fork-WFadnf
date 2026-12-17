package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

@Composable
internal fun Modifier.fabWater(data: FabUsage?, expansion: Float): Modifier {
    if (data == null) return this
    val level = animateFloatAsState(data.fraction ?: 0f, rememberFixedSpec(260), label = "inputLevel")
    val moving = data.running && LocalAnimationsEnabled.current
    val phase = remember { Animatable(0f) }
    LaunchedEffect(moving) {
        if (moving) while (true) {
            phase.snapTo(0f)
            phase.animateTo(6.2831855f, tween(1450, easing = LinearEasing))
        }
    }
    val path = remember { Path() }
    val accent = data.accent()
    return drawBehind {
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
        drawPath(path, accent.copy(alpha = 0.42f * (1f - 4f * expansion)))
    }
}

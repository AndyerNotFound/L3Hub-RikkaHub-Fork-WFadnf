package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import kotlin.math.abs
import kotlin.math.roundToInt

// A single large step at the hidden boundary is common with passive IME changes.
// Keep the system's own intermediate frames, including interactive dismissal.
internal fun needsImeTransition(previous: Int, next: Int, threshold: Int): Boolean =
    (previous == 0 || next == 0) && abs(next - previous) > threshold

@Composable
internal fun rememberChatImeInsets(): WindowInsets {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val spec = rememberFixedSpec<Float>(200)
    val bottom = remember(ime, density) { Animatable(ime.getBottom(density).toFloat()) }
    LaunchedEffect(bottom, spec) {
        val threshold = with(density) { 96.dp.roundToPx() }
        var previous = bottom.value.roundToInt()
        snapshotFlow { ime.getBottom(density) }.collectLatest { next ->
            val animate = needsImeTransition(previous, next, threshold)
            previous = next
            if (animate) bottom.animateTo(next.toFloat(), spec) else bottom.snapTo(next.toFloat())
        }
    }
    // Read the animated value during layout and drawing, without recomposing ChatPage.
    return remember(ime, bottom) {
        object : WindowInsets by ime {
            override fun getBottom(density: Density): Int = bottom.value.roundToInt()
        }
    }
}

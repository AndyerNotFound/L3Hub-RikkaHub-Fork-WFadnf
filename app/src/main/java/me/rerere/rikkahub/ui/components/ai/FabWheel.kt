package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import me.rerere.rikkahub.data.model.FloatingBarItem
import androidx.compose.ui.graphics.Color
import me.rerere.rikkahub.ui.components.fab.SpectrumColors
import me.rerere.rikkahub.ui.components.fab.spectrumFill
import me.rerere.rikkahub.ui.components.fab.spectrumIcon
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

/** The original pointer stays on the FAB. The popup only draws the targets. */
@Composable
internal fun fabWheelGesture(
    items: List<FloatingBarItem>,
    radius: Dp,
    voiceLabel: String,
    tap: () -> Unit,
    voice: (() -> Unit)?,
    select: (FloatingBarItem) -> Unit,
    holding: (Boolean) -> Unit,
): Modifier {
    val capture = rememberHeldCapture()
    val onTap by rememberUpdatedState(tap)
    val onVoice by rememberUpdatedState(voice)
    val onSelect by rememberUpdatedState(select)
    val onHolding by rememberUpdatedState(holding)
    val haptic = LocalHapticFeedback.current
    val pixels = with(LocalDensity.current) { radius.toPx() }
    val centers = remember(items.size, pixels) { wheelCenters(items.size, pixels) }
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Int?>(null) }
    val progress by animateFloatAsState(if (open) 1f else 0f, rememberFixedSpec(170), label = "fabWheel")
    if (items.isNotEmpty() && (open || progress > 0f)) {
        WheelTargets(items, centers, radius, selected, progress)
    }
    val actions = items.map { item ->
        CustomAccessibilityAction(item.label()) {
            onSelect(item)
            true
        }
    }
    return Modifier.semantics {
        role = Role.Button
        onClick {
            onTap()
            true
        }
        if (voice != null) onLongClick(voiceLabel) {
            onVoice?.invoke()
            true
        }
        customActions = actions
    }.pointerInput(items, pixels) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            // Distinguish a cancelled press (false) from the timeout (null).
            val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                val up = waitForUpOrCancellation()
                up?.consume()
                up != null
            }
            if (early != null) {
                if (early) onTap()
                return@awaitEachGesture
            }
            open = true
            onHolding(true)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            var cancelCapture = if (onVoice != null) capture() else null
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val point = change.position - Offset(size.width / 2f, size.height / 2f)
                    if (point.getDistance() >= pixels * 0.45f) {
                        cancelCapture?.invoke()
                        cancelCapture = null
                    }
                    val index = wheelTarget(centers, point, pixels)
                    if (index != selected && index != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    selected = index
                    change.consume()
                    if (!change.pressed) {
                        if (index != null) onSelect(items[index])
                        break
                    }
                }
            } finally {
                cancelCapture?.invoke()
                open = false
                selected = null
                onHolding(false)
            }
        }
    }
}

@Composable
private fun WheelTargets(
    items: List<FloatingBarItem>,
    centers: List<Offset>,
    radius: Dp,
    selected: Int?,
    progress: Float,
) {
    val diameter = minOf(48.dp, radius * 0.39f)
    Popup(alignment = Alignment.BottomCenter) {
        Box(Modifier.size(radius * 2 + FabSize, radius + FabSize), contentAlignment = Alignment.BottomCenter) {
            selected?.let { items.getOrNull(it) }?.let { item ->
                Surface(
                    modifier = Modifier.padding(bottom = FabSize + 8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                ) {
                    Text(
                        item.label(), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            items.forEachIndexed { index, item ->
                val accent = if (index == 0) {
                    if (LocalDarkMode.current) Color.White else Color.Black
                } else SpectrumColors[(index - 1) % SpectrumColors.size]
                val active = selected == index
                val emphasis by animateFloatAsState(if (active) 1f else 0f, rememberFixedSpec(90), label = "wheelTarget")
                val center = centers[index]
                Surface(
                    modifier = Modifier.size(diameter).graphicsLayer {
                        translationX = center.x * progress
                        translationY = center.y * progress + size.height / 2f - FabSize.toPx() / 2f
                        alpha = progress
                        scaleX = progress * (1f + emphasis * 0.18f)
                        scaleY = scaleX
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = if (active) 6.dp else 2.dp,
                ) {
                    Box(Modifier.fillMaxSize().spectrumFill(accent, emphasis), contentAlignment = Alignment.Center) {
                        Icon(item.icon, item.label(), Modifier.size(24.dp), tint = spectrumIcon(accent, emphasis))
                    }
                }
            }
        }
    }
}

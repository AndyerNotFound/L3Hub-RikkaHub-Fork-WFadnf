package me.rerere.rikkahub.ui.components.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.wheelItems
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

internal val LocalNoticeCount = androidx.compose.runtime.compositionLocalOf { 0 }

// Measure the editor at its final width even while the material surface is changing
// bounds. Rewrapping a long draft at every intermediate width is prohibitively expensive.
@Composable
internal fun ChatInputContainer(
    fullscreenProgress: Float,
    appearance: FabAppearance?,
    expanded: Boolean,
    editorShape: Shape,
    color: Color,
    haze: HazeState,
    settings: DisplaySetting,
    audioInput: Boolean,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    onWheelAction: (FloatingBarItem) -> Unit,
    editor: @Composable (Boolean) -> Unit,
) {
    val floating = appearance != null
    val usage = LocalFabUsage.current.takeIf { floating }
    val wheel = remember(settings.fabWheelItems) { settings.fabWheelItems.wheelItems() }
    var holding by remember { mutableStateOf(false) }
    val round = holding || appearance?.microphone == true
    val boundsSpec = rememberFixedSpec<Float>(if (expanded) 280 else 200)
    val progress by animateFloatAsState(if (expanded) 1f else 0f, boundsSpec, label = "composerBounds")
    val t = if (floating) progress.coerceIn(0f, 1f) else 1f
    val side by animateDpAsState(when {
        round -> 72.dp
        appearance?.ring == true && usage == null -> 48.dp
        else -> FabSize
    }, rememberSpatialSpec(), label = "composerSide")
    val radius by animateDpAsState(when {
        round -> 36.dp
        appearance?.ring == true && usage == null -> 24.dp
        else -> 16.dp
    }, rememberSpatialSpec(), label = "composerRadius")
    val tint by animateColorAsState(if (appearance == null) color else fabColor(appearance), rememberEffectsSpec())
    val shape = when {
        floating -> RoundedCornerShape(lerp(radius, 32.dp * (1f - fullscreenProgress), t))
        fullscreenProgress > 0f -> RoundedCornerShape(settings.uiCornerRadius.dp * (1f - fullscreenProgress))
        else -> editorShape
    }
    val editorColor = if (usage?.stats != null || settings.effectiveBackgroundEffect == BackgroundEffectType.OFF) color else Color.Transparent
    val base = if (floating) androidx.compose.ui.graphics.lerp(tint, editorColor, t) else editorColor
    val background = androidx.compose.ui.graphics.lerp(base, color.copy(alpha = 1f), fullscreenProgress)
    val border = MaterialTheme.colorScheme.outlineVariant
    // Also guard against a double tap when the system disables animations.
    var armed by remember(expanded) { mutableStateOf(!floating) }
    LaunchedEffect(expanded, floating) {
        if (expanded && floating) {
            kotlinx.coroutines.delay(250)
            armed = true
        }
    }
    val mounted = expanded || t > 0f
    val surfaceBounds = remember { ComposerSurfaceBounds() }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            val wheelRadius = minOf(132.dp, (maxWidth - FabSize) / 2).coerceAtLeast(1.dp)
            val inset = ((80.dp - side) / 2f).coerceAtLeast(0.dp) * (1f - t)
            // Reserve the ring outside the surface without narrowing the editor's constraints.
            val bounds = if (!floating) Modifier else Modifier.fabInset(inset)
            // 固定在输入框后面，编辑器变宽时不重新排版两侧统计。
            if (usage != null && t < 1f) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.padding(bottom = 8.dp).height(64.dp)) {
                        ContextUsageMeter(usage, interactive = !expanded && t == 0f)
                    }
                }
            }
            Surface(
                modifier = bounds.clip(shape)
                    .onGloballyPositioned { coords ->
                        val position = coords.positionInWindow()
                        surfaceBounds.rect = Rect(
                            position.x, position.y,
                            position.x + coords.size.width, position.y + coords.size.height,
                        )
                    }
                    .then(if (mounted) Modifier.chatInputHaze(haze, settings, color, shape) else Modifier),
                shape = shape,
                border = if (floating) BorderStroke(1.5.dp, border.copy(alpha = t)) else BorderStroke(1.dp, border.copy(alpha = 0.5f)),
                color = background,
            ) {
                Box(
                    Modifier.fabWater(usage.takeIf { t < 0.25f }, t).layout { measurable, constraints ->
                        val child = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val start = side.toPx()
                        val w = constraints.constrainWidth((start + (child.width - start) * t).roundToInt())
                        val h = constraints.constrainHeight((start + (child.height - start) * t).roundToInt())
                        layout(w, h) { child.placeRelative((w - child.width) / 2, h - child.height) }
                    },
                ) {
                    if (mounted) {
                        CompositionLocalProvider(LocalComposerSurfaceBounds provides surfaceBounds) {
                            Box(Modifier.fillMaxWidth().graphicsLayer { alpha = ((t - 0.4f) / 0.6f).coerceIn(0f, 1f) }) {
                                editor(expanded && armed && progress == 1f)
                            }
                        }
                    }
                }
            }
            if (appearance != null && t < 1f) {
                Box(Modifier.padding(8.dp).size(FabSize)) {
                    ChatInputFab(
                        appearance, tint, { t }, audioInput, onClick, onHold, !expanded,
                        wheel, wheelRadius, onWheelAction, { holding = it }, holding,
                    )
                    val count = LocalNoticeCount.current
                    if (count > 0) {
                        androidx.compose.material3.Badge(
                            modifier = Modifier.align(Alignment.TopEnd).graphicsLayer {
                                alpha = (1f - t * 3f).coerceIn(0f, 1f)
                            },
                        ) {
                            androidx.compose.material3.Text(if (count > 99) "99+" else count.toString())
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.fabInset(inset: Dp): Modifier = layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    val gap = inset.roundToPx()
    val width = constraints.constrainWidth(child.width + gap * 2)
    val height = constraints.constrainHeight(child.height + gap * 2)
    layout(width, height) {
        child.placeRelative((width - child.width) / 2, (height - child.height) / 2)
    }
}

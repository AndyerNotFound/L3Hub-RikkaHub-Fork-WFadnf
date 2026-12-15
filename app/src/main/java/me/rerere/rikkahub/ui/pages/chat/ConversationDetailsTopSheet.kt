package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.ui.components.SeparateWindowContent

internal fun shouldDismissDetails(dragDp: Float, velocityDp: Float): Boolean =
    dragDp <= -64f || velocityDp <= -600f

// 底部安全区在动画层外消费，只限制可用高度，不计入面板背景和滑动距离。
internal fun Modifier.topSheetBounds(wrap: Boolean, safe: WindowInsets): Modifier =
    if (wrap) windowInsetsPadding(safe.only(WindowInsetsSides.Bottom)) else this

@Composable
internal fun ConversationDetailsTopSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    wrapContentHeight: Boolean = false,
    content: @Composable () -> Unit,
) {
    val transition = remember { MutableTransitionState(false) }
    transition.targetState = visible
    if (!visible && transition.isIdle && !transition.currentState) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        SeparateWindowContent {
            val slide = rememberSlideSpec<IntOffset>(easing = FastOutSlowInEasing)
            val density = LocalDensity.current.density
            val collapse = stringResource(R.string.chat_page_details_collapse)
            var offset by remember { mutableFloatStateOf(0f) }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = collapse,
                    onClick = onDismiss,
                ))
                AnimatedVisibility(
                    visibleState = transition,
                    modifier = Modifier.topSheetBounds(wrapContentHeight, WindowInsets.safeDrawing),
                    enter = slideInVertically(slide) { -it },
                    exit = slideOutVertically(slide) { -it },
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (wrapContentHeight) Modifier else Modifier.fillMaxHeight(0.75f))
                            .graphicsLayer { translationY = offset },
                        shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.safeDrawingPadding()) {
                            Box(Modifier.weight(1f, fill = !wrapContentHeight)) { content() }
                            // 仅拖柄接管竖向手势，正文可以独立滚动。
                            Box(
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                                    .draggable(
                                        state = rememberDraggableState { delta ->
                                            offset = (offset + delta).coerceAtMost(0f)
                                        },
                                        orientation = Orientation.Vertical,
                                        onDragStopped = { velocity ->
                                            if (shouldDismissDetails(offset / density, velocity / density)) {
                                                onDismiss()
                                            } else {
                                                offset = 0f
                                            }
                                        },
                                    )
                                    .clickable(onClickLabel = collapse, onClick = onDismiss),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(32.dp, 4.dp).background(
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    CircleShape,
                                ))
                            }
                        }
                    }
                }
            }
        }
    }
}

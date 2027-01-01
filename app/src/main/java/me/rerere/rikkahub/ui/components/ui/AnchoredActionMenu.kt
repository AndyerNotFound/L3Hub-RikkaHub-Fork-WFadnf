package me.rerere.rikkahub.ui.components.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.popup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntRect
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

private const val MenuExpandFromScale = 0.86f

/** 锚点留在列表内，实际菜单由同一窗口的宿主绘制，不参与列表测量、裁切或背景采样。 */
@Composable
internal fun AnchoredActionMenu(
    onDismissRequest: () -> Unit,
    content: @Composable (runAfterDismiss: (() -> Unit) -> Unit) -> Unit,
) {
    val host = checkNotNull(LocalActionMenuHost.current) { "Missing action menu host" }
    val dismiss by rememberUpdatedState(onDismissRequest)
    val latestContent by rememberUpdatedState(content)
    val locals by rememberUpdatedState(currentCompositionLocalContext)
    val entry = remember {
        AnchoredMenuEntry(onDismiss = { dismiss() }) { after ->
            CompositionLocalProvider(locals) { latestContent(after) }
        }
    }
    DisposableEffect(host, entry) {
        host.menu?.onDismiss?.invoke()
        host.menu = entry
        onDispose { if (host.menu === entry) host.menu = null }
    }
    // 与 Compose Popup 的锚点约定一致：取父节点（气泡、更多按钮或文件夹行）。
    Layout(
        content = {},
        modifier = Modifier.onGloballyPositioned {
            entry.anchor = it.parentLayoutCoordinates?.boundsInWindow()?.roundToIntRect()
        },
    ) { _, _ -> layout(0, 0) {} }
}

@Composable
internal fun AnchoredMenuLayer(entry: AnchoredMenuEntry, backdrop: HazeState, modifier: Modifier) {
    val anchor = entry.anchor ?: return
    val enterSpec = rememberSpatialSpec<Float>()
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val focus = remember { FocusRequester() }
    BackHandler { closing = true }
    LaunchedEffect(focus) { focus.requestFocus() }
    LaunchedEffect(closing) {
        progress.animateTo(if (closing) 0f else 1f, enterSpec)
        if (!closing) return@LaunchedEffect
        val action = pendingAction
        pendingAction = null
        entry.onDismiss()
        action?.invoke()
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(entry) {
            detectTapGestures { closing = true }
        })
        ActionMenuSurface(
            modifier = modifier.fillMaxSize().padding(MessageMenuMargin)
                .placeAnchoredMenu(anchor) { progress.value }
                .semantics {
                    popup()
                    dismiss { closing = true; true }
                }
                .onPreviewKeyEvent {
                    if (it.key != Key.Escape) return@onPreviewKeyEvent false
                    if (it.type == KeyEventType.KeyUp) closing = true
                    true
                }
                .focusRequester(focus).focusGroup(),
            hazeState = backdrop,
        ) {
            entry.content { action ->
                if (!closing) {
                    pendingAction = action
                    closing = true
                }
            }
        }
    }
}

/** 按宿主实际可用区域约束菜单；Sheet 的原点不一定在窗口左上角。 */
private fun Modifier.placeAnchoredMenu(anchor: IntRect, progress: () -> Float) = layout { measurable, limits ->
    val width = minOf(limits.maxWidth, MessageMenuMaxWidth.roundToPx())
    val menu = measurable.measure(Constraints(
        minWidth = width,
        maxWidth = width,
        maxHeight = (limits.maxHeight * 0.6f).roundToInt(),
    ))
    val area = IntSize(limits.maxWidth, limits.maxHeight)
    layout(area.width, area.height) place@{
        val origin = coordinates?.positionInWindow()?.round() ?: return@place
        val local = anchor.translate(-origin)
        val offset = actionMenuOffset(local, area, IntSize(menu.width, menu.height), MessageMenuMargin.roundToPx())
        val below = offset.y + menu.height / 2 >= local.center.y
        menu.placeWithLayer(offset) {
            val shown = progress()
            alpha = shown.coerceIn(0f, 1f)
            scaleX = MenuExpandFromScale + (1f - MenuExpandFromScale) * shown
            scaleY = scaleX
            transformOrigin = TransformOrigin(1f, if (below) 0f else 1f)
        }
    }
}

/** 保持物理右缘对齐。先试下方，再试上方，两边都放不下时选较宽松的一侧。 */
internal fun actionMenuOffset(anchor: IntRect, area: IntSize, menu: IntSize, gap: Int): IntOffset {
    val bottomLimit = (area.height - menu.height).coerceAtLeast(0)
    val below = anchor.bottom + gap
    val above = anchor.top - gap - menu.height
    val y = when {
        below <= bottomLimit -> below
        above >= 0 -> above
        anchor.center.y < area.height / 2 -> bottomLimit
        else -> 0
    }
    val x = (anchor.right - menu.width).coerceIn(0, (area.width - menu.width).coerceAtLeast(0))
    return IntOffset(x, y.coerceIn(0, bottomLimit))
}

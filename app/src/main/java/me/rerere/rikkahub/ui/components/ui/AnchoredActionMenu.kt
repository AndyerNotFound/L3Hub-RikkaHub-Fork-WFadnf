package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

// 展开动画的起始缩放：从锚点那个角开始长，不从 0 开始，否则像是凭空冒出来
private const val MenuExpandFromScale = 0.86f

@Composable
internal fun AnchoredActionMenu(
    onDismissRequest: () -> Unit,
    content: @Composable (runAfterDismiss: (() -> Unit) -> Unit) -> Unit,
) {
    val enterSpec = rememberSpatialSpec<Float>()
    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerDpSize
    val marginPx = with(density) { MessageMenuMargin.roundToPx() }
    val progress = remember { Animatable(0f) }
    // 展开原点跟着菜单位置走：贴在锚点下方从右上角长出来，翻到上方从右下角长回去
    var originY by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    val positionProvider = remember(density, marginPx) {
        ActionMenuPositionProvider(marginPx) { placedBelow ->
            originY = if (placedBelow) 0f else 1f
        }
    }
    // 收回分两步：反向动画演完，再让外层把菜单从组合里拿掉，否则会瞬间消失
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val dismiss: () -> Unit = { closing = true }
    // 条目上的动作要等菜单收回去再执行：动画还在演就把下一个窗口翻上来，两个窗口会叠着，
    // 那一下点击也会被还活着的 popup 吃掉
    val dismissAfter: (() -> Unit) -> Unit = { action ->
        if (!closing) {
            pendingAction = action
            closing = true
        }
    }
    val dismissRequest = rememberUpdatedState(onDismissRequest)
    LaunchedEffect(closing) {
        progress.animateTo(if (closing) 0f else 1f, enterSpec)
        if (!closing) return@LaunchedEffect
        val action = pendingAction
        pendingAction = null
        action?.invoke()
        dismissRequest.value()
    }
    // 宽度取「窗口能给的」与「菜单想要的」里小的那个。下限不能用绝对 dp：
    // 分屏小窗比 200dp 还窄时，写死的下限会把菜单顶出窗口，右边被裁掉
    val menuWidth = minOf(MessageMenuMaxWidth, windowSize.width - MessageMenuMargin * 2)
    // 高度只占窗口六成：菜单再高就会盖住它对着的那个锚点，看不清在操作哪条消息。
    // 放不下的条目走内部滚动，这与 Material 菜单的常态一致
    val maxHeight = windowSize.height * 0.6f

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = dismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        // 外面这层留白是给阴影的：popup 窗口会把边界外的绘制裁掉，不留白就没有阴影
        Box(
            modifier = Modifier
                .padding(MessageMenuMargin)
                // 只缩放绘制，不动布局：popup 的测量尺寸始终是最终大小，位置不会跟着抖
                .graphicsLayer {
                    val shown = progress.value
                    // 弹簧会略微过冲，透明度夹回 0..1，缩放那点回弹留着
                    alpha = shown.coerceIn(0f, 1f)
                    val scale = MenuExpandFromScale + (1f - MenuExpandFromScale) * shown
                    scaleX = scale
                    scaleY = scale
                    // 贴着锚点的那个角不动，菜单从那里长出来
                    transformOrigin = TransformOrigin(1f, originY)
                },
        ) {
            ActionMenuSurface(Modifier.width(menuWidth).heightIn(max = maxHeight)) {
                content(dismissAfter)
            }
        }
    }
}

/**
 * 把菜单贴在锚点旁边：先试锚点下方，放不下翻到上方，都放不下就贴住窗口下沿；
 * 水平方向让菜单右缘对齐锚点右缘，再整体收进窗口。
 */
private class ActionMenuPositionProvider(
    private val marginPx: Int,
    // 告诉菜单这次落在锚点的哪一侧，展开动画的原点据此选上边还是下边
    private val onPlacedBelow: (Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        // popupContentSize 里已经含了外层那圈留给阴影的边距，这里再加一次
        // 会让锚点和菜单之间的实际间隙变成两倍
        val below = anchorBounds.bottom
        val above = anchorBounds.top - popupContentSize.height
        val bottomLimit = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = when {
            below + popupContentSize.height <= windowSize.height - marginPx -> below
            above >= marginPx -> above
            // 两边都放不下时往空间大的一侧贴边，不要一律往下压，否则菜单会整块压住锚点
            anchorBounds.center.y < windowSize.height / 2 -> bottomLimit
            else -> marginPx
        }
        val x = (anchorBounds.right - popupContentSize.width)
            .coerceAtMost(windowSize.width - popupContentSize.width - marginPx)
            .coerceAtLeast(marginPx)
        // 按菜单中心落在锚点中心的哪一侧判断，贴边压缩的情况也算得对
        onPlacedBelow(y + popupContentSize.height / 2 >= anchorBounds.center.y)
        return IntOffset(x, y)
    }
}

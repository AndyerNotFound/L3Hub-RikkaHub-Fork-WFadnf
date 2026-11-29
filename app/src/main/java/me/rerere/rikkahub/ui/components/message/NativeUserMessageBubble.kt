package me.rerere.rikkahub.ui.components.message

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import me.rerere.rikkahub.data.datastore.CornerStyle
import me.rerere.rikkahub.ui.theme.LocalCornerScale
import me.rerere.rikkahub.ui.theme.LocalCornerStyle
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.views.chat.UserMessageBubbleView
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext

/**
 * 用户消息气泡的原生外壳（Java [UserMessageBubbleView]）+ Compose 正文槽。
 *
 * <p>形状、按压反馈、圆角弹簧形变全在 Java 外壳里做（见 [UserMessageBubbleView]）；正文
 * （附件卡、OCR 结果、可折叠长文、引用）仍是原来的 Compose，用一颗 [ComposeView] 塞进外壳的
 * 唯一子位——和思维链卡 {@code NativeChainOfThought} 的「Java 壳 + Compose 槽」同一套做法。
 *
 * <p>正文用 {@link rememberUpdatedState} 兜住最新 lambda：消息被编辑后父层重组的 content 会换新，
 * 外壳里的那份组合读的是最新值，不会停在建 View 那一刻的旧 parts。
 */
@Composable
internal fun NativeUserMessageBubble(
    color: Color,
    joinedToPrevious: Boolean,
    joinedToNext: Boolean,
    interactive: Boolean,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    onLongClickLabel: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val nativeContext = rememberNativeChatContext()
    val hostView = LocalView.current
    val parentComposition = rememberCompositionContext()
    val cornerStyle = LocalCornerStyle.current
    val cornerScale = LocalCornerScale.current
    val rippleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f).toArgb()

    // 点击 / 长按 / 正文都取最新值，避免停留在建 View 那一轮
    val onClickState = rememberUpdatedState(onClick)
    val onLongClickState = rememberUpdatedState(onLongClick)
    val contentState = rememberUpdatedState(content)

    AndroidView(
        modifier = modifier,
        factory = {
            UserMessageBubbleView(nativeContext).apply {
                setContent(
                    newBubbleContentView(hostView, parentComposition) {
                        // 子组合继承父层的 CompositionLocal（主题、LocalUiSlots 都在），
                        // 正文色走用户气泡的文字色。
                        CompositionLocalProvider(
                            LocalContentColor provides LocalUiSlots.current.userBubbleText,
                        ) {
                            Box(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                                contentState.value()
                            }
                        }
                    },
                )
                setOnClickListener { onClickState.value?.invoke() }
                setOnLongClickListener {
                    val callback = onLongClickState.value
                    if (callback != null) {
                        callback()
                        true
                    } else {
                        false
                    }
                }
            }
        },
        onRelease = { view ->
            (view.getChildAt(0) as? ComposeView)?.disposeComposition()
            view.removeAllViews()
        },
        update = { view ->
            view.setAppearance(
                color.toArgb(),
                rippleColor,
                joinedToPrevious,
                joinedToNext,
                interactive,
                cornerStyle == CornerStyle.CUT,
                cornerScale,
            )
            view.isClickable = interactive
            view.isLongClickable = interactive && onLongClick != null
            if (view.isLongClickable) {
                ViewCompat.replaceAccessibilityAction(
                    view,
                    AccessibilityActionCompat.ACTION_LONG_CLICK,
                    onLongClickLabel,
                ) { _, _ -> view.performLongClick() }
            } else {
                ViewCompat.removeAccessibilityAction(view, AccessibilityActionCompat.ACTION_LONG_CLICK.id)
            }
        },
    )
}

/**
 * 槽位里的 ComposeView：继承宿主的组合上下文（主题、CompositionLocal 全带过来），
 * 再把 View 树的 owner 钉上，挂进 Java 壳也能正常组合。与思维链槽位的做法一致。
 */
private fun newBubbleContentView(
    hostView: View,
    parentComposition: CompositionContext,
    content: @Composable () -> Unit,
): ComposeView = ComposeView(hostView.context).apply {
    setParentCompositionContext(parentComposition)
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
    hostView.findViewTreeLifecycleOwner()?.let(::setViewTreeLifecycleOwner)
    hostView.findViewTreeSavedStateRegistryOwner()?.let(::setViewTreeSavedStateRegistryOwner)
    hostView.findViewTreeViewModelStoreOwner()?.let(::setViewTreeViewModelStoreOwner)
    setContent(content)
}

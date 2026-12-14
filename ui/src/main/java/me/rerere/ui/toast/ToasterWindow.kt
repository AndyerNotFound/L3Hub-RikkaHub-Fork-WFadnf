package me.rerere.ui.toast

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** 普通页面保持原位绘制；Dialog / ModalBottomSheet 获得焦点后，改在同一 Activity 的新窗口绘制。 */
@Composable
fun ToasterWindow(state: ToasterState, modifier: Modifier = Modifier) {
    if (state.items.isEmpty()) return
    val activity = LocalActivity.current
    val unavailable = remember(activity) { mutableStateOf(false) }
    if (activity == null || activity.isFinishing || activity.isDestroyed ||
        LocalWindowInfo.current.isWindowFocused || unavailable.value
    ) {
        Toaster(state, modifier)
        return
    }

    val host = LocalView.current
    val parent = rememberCompositionContext()
    // 嵌套弹窗之间切换时主窗口始终失焦；新提示到来时需要排在最新的弹窗之上。
    DisposableEffect(activity, host, parent, state, state.items.last().id) {
        val manager = activity.windowManager
        val view = ComposeView(activity).apply {
            setParentCompositionContext(parent)
            setViewTreeLifecycleOwner(host.findViewTreeLifecycleOwner())
            setViewTreeViewModelStoreOwner(host.findViewTreeViewModelStoreOwner())
            setViewTreeSavedStateRegistryOwner(host.findViewTreeSavedStateRegistryOwner())
            setContent { Toaster(state) }
        }
        // 由 Activity 的 WindowManager 提供应用 token，而不是挂到主窗口下面的子面板。
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }
        try {
            manager.addView(view, params)
        } catch (_: WindowManager.BadTokenException) {
            // Activity 退出过程中 token 可能已失效，回退到原有布局。
            view.disposeComposition()
            unavailable.value = true
            return@DisposableEffect onDispose { }
        }
        onDispose {
            manager.removeViewImmediate(view)
            view.disposeComposition()
        }
    }
}

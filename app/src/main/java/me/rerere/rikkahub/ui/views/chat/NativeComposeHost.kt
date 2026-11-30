package me.rerere.rikkahub.ui.views.chat

import android.view.ViewGroup
import androidx.compose.runtime.CompositionContext
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * 把一段 Compose 内容挂进纯 View 的宿主：侧栏图标位、侧栏插槽、昵称弹层的头像。
 *
 * 这类 `ComposeView` 都是本层 new 出来的，祖先里没有 `AndroidView` 打的那个组合标记，
 * 所以 `ComposeView` 会退到「所属窗口的 recomposer」去起一个新组合。
 * 新组合只带框架级的那几个 local（`LocalContext`、`LocalLifecycleOwner` 之类），
 * 应用自己下发的一概没有 —— `LocalToaster`、`LocalSettings`、`MaterialTheme`
 * 全都不在里面。于是头像一进组合读 `LocalToaster.current` 就抛
 * `IllegalStateException: Not provided`。
 *
 * 补法是 [ComposeView.setParentCompositionContext]：显式认宿主的组合当父节点，
 * 内容就成了那一段组合的子组合，provider 一路继承下来。这一步必须在 `setContent`
 * 之前做 —— 组合已经建起来再换父节点，框架会先销毁再重建。
 *
 * ViewTree 的三个 owner 是另一条线：`ComposeView` 挂窗口时要求能给得出
 * `ViewLifecycleOwner` 与 `SavedStateRegistryOwner`，否则抛的是另一句文案
 * （`doesn't propagate ViewTreeLifecycleOwner`）。弹层窗口和临时 new 出来的视图
 * 都可能还不知道自己的 owner，这里一并钉上。
 *
 * 用法（Kotlin 侧）：
 * ```
 * NativeComposeHost.mount(container, env) { view ->
 *     view.setContent { UIAvatar(...) }
 * }
 * ```
 * `env` 由 Compose 那一层用 `rememberCompositionContext()` 与三个 `Local*Owner` 组装，
 * 一辈子跟着那一段组合走。
 */
object NativeComposeHost {

    /**
     * 宿主那一段组合的环境：父组合 + 三个 ViewTree owner。
     *
     * 一次性组装好反复用。父组合不能省 —— 省了就是上面那个崩溃；owner 不能省 ——
     * 挂窗口那一拍会抛另一句。
     */
    class Env(
        @JvmField val compositionContext: CompositionContext,
        @JvmField val lifecycleOwner: LifecycleOwner,
        @JvmField val savedStateRegistryOwner: SavedStateRegistryOwner,
        @JvmField val viewModelStoreOwner: ViewModelStoreOwner?,
    )

    /**
     * 新建一个 ComposeView 挂进 [container]，父组合与 owner 都先钉好。
     *
     * 布局参数交给容器决定（`addView(view)`），和原来手写的那几处一致 ——
     * FrameLayout 会铺满，LinearLayout 会用 wrap，不在这里替容器做主。
     *
     * @return 挂上去的 view；[content] 里已经可以接着调 `setContent`
     */
    @JvmStatic
    fun mount(
        container: ViewGroup,
        env: Env,
        content: (ComposeView) -> Unit,
    ): ComposeView {
        val view = ComposeView(container.context)
        // 顺序有讲究：父组合必须在 setContent / 挂窗口之前设好，
        // 否则框架会先用窗口 recomposer 起一段独立组合，再改就要整段销毁重建
        view.setParentCompositionContext(env.compositionContext)
        view.setViewTreeLifecycleOwner(env.lifecycleOwner)
        view.setViewTreeSavedStateRegistryOwner(env.savedStateRegistryOwner)
        env.viewModelStoreOwner?.let { view.setViewTreeViewModelStoreOwner(it) }
        content(view)
        container.addView(view)
        return view
    }

    /**
     * 清空容器，先销毁里面的 Compose 组合再摘视图。
     *
     * 凡是「重挂之前先清一遍」的地方都该走这里。直接 `removeAllViews` 只是
     * 把 View 从树上摘下来，组合要等默认策略在 detach 时才收；弹层关掉那条路径上
     * 窗口已经没了，收得更晚。显式销毁可以把 `DisposableEffect` 的清理、
     * 选图 launcher 的注销都放在该放的那一拍。
     */
    @JvmStatic
    fun disposeChildren(container: ViewGroup) {
        for (i in container.childCount - 1 downTo 0) {
            (container.getChildAt(i) as? AbstractComposeView)?.disposeComposition()
        }
        container.removeAllViews()
    }
}

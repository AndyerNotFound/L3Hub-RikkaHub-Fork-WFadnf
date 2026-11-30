package me.rerere.rikkahub.ui.views.chat;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.compose.runtime.CompositionContext;
import androidx.compose.ui.platform.AbstractComposeView;
import androidx.compose.ui.platform.ComposeView;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModelStoreOwner;
import androidx.lifecycle.ViewTreeLifecycleOwner;
import androidx.lifecycle.ViewTreeViewModelStoreOwner;
import androidx.savedstate.SavedStateRegistryOwner;
import androidx.savedstate.ViewTreeSavedStateRegistryOwner;

/**
 * 把一段 Compose 内容挂进纯 View 的宿主：侧栏图标位、侧栏插槽、昵称弹层的头像。
 *
 * <p>这类 {@code ComposeView} 都是本层 new 出来的，祖先里没有 {@code AndroidView}
 * 打的那个组合标记，所以 {@code ComposeView} 会退到「所属窗口的 recomposer」去起一个新组合。
 * 新组合只带框架级的那几个 local（{@code LocalContext}、{@code LocalLifecycleOwner} 之类），
 * 应用自己下发的一概没有 —— {@code LocalToaster}、{@code LocalSettings}、{@code MaterialTheme}
 * 全都不在里面。于是头像一进组合读 {@code LocalToaster.current} 就抛
 * {@code IllegalStateException: Not provided}。
 *
 * <p>补法是 {@link ComposeView#setParentCompositionContext}：显式认宿主的组合当父节点，
 * 内容就成了那一段组合的子组合，provider 一路继承下来。这一步必须在 {@code setContent}
 * 之前做 —— 组合已经建起来再换父节点，框架会先销毁再重建。
 *
 * <p>ViewTree 的三个 owner 是另一条线：{@code ComposeView} 挂窗口时要求能给得出
 * {@code ViewLifecycleOwner} 与 {@code SavedStateRegistryOwner}，否则抛的是另一句文案
 * （{@code doesn't propagate ViewTreeLifecycleOwner}）。弹层窗口和临时 new 出来的视图
 * 都可能还不知道自己的 owner，这里一并钉上。
 *
 * <p>为什么这段在 Java：宿主侧（{@link NativeSidebar}、{@link NativeNicknameSheet}）
 * 已经在 Java 了，谁清空容器、谁就要负责把里面的组合一起销毁 —— 只 {@code removeAllViews}
 * 会把 composition 留在原处，直到下次 GC 才收，顺手还会漏掉 {@code DisposableEffect} 的清理。
 *
 * <p>用法：
 * <pre>{@code
 * NativeComposeHost.mount(container, env, view -> view.setContent(() -> {
 *     UIAvatar(...);
 * }));
 * }</pre>
 * {@code env} 由 Compose 那一层用 {@code rememberCompositionContext()} 与三个
 * {@code Local*Owner} 组装，一辈子跟着那一段组合走；{@code content} 是纯 Kotlin
 * 的 {@code setContent} 调用 —— Java 这边拼不出 {@code @Composable} 函数，只做挂载与清理。
 */
public final class NativeComposeHost {

    private NativeComposeHost() {
    }

    /**
     * 挂进 ComposeView 的内容。
     *
     * <p>抽成接口而不是直接收 {@code Function0<Unit>}：{@code @Composable} lambda 在
     * Kotlin 源码里不是普通的 {@code () -> Unit}，只有写成「拿到 view 再调 setContent」
     * 才能从 Kotlin 侧传过来。
     */
    public interface Content {
        /** 在挂载前调用。{@code view} 的父组合与 owner 都已经设好。 */
        void setContent(@NonNull ComposeView view);
    }

    /**
     * 宿主那一段组合的环境：父组合 + 三个 ViewTree owner。
     *
     * <p>一次性组装好反复用。父组合不能省 —— 省了就是本次崩溃；owner 不能省 ——
     * 挂窗口那一拍会抛另一句。
     */
    public static final class Env {
        @NonNull public final CompositionContext compositionContext;
        @NonNull public final LifecycleOwner lifecycleOwner;
        @NonNull public final SavedStateRegistryOwner savedStateRegistryOwner;
        @Nullable public final ViewModelStoreOwner viewModelStoreOwner;

        public Env(
                @NonNull CompositionContext compositionContext,
                @NonNull LifecycleOwner lifecycleOwner,
                @NonNull SavedStateRegistryOwner savedStateRegistryOwner,
                @Nullable ViewModelStoreOwner viewModelStoreOwner
        ) {
            this.compositionContext = compositionContext;
            this.lifecycleOwner = lifecycleOwner;
            this.savedStateRegistryOwner = savedStateRegistryOwner;
            this.viewModelStoreOwner = viewModelStoreOwner;
        }
    }

    /**
     * 新建一个 ComposeView 挂进 {@code container}，父组合与 owner 都先钉好。
     *
     * <p>布局参数交给容器决定（{@code addView(view)}），和原来手写的那几处一致 ——
     * FrameLayout 会铺满，LinearLayout 会用 wrap，不在这里替容器做主。
     *
     * @return 挂上去的 view；{@code content} 里已经可以接着调 {@code setContent}
     */
    @NonNull
    public static ComposeView mount(
            @NonNull ViewGroup container,
            @NonNull Env env,
            @NonNull Content content
    ) {
        ComposeView view = new ComposeView(container.getContext());
        // 顺序有讲究：父组合必须在 setContent / 挂窗口之前设好，
        // 否则框架会先用窗口 recomposer 起一段独立组合，再改就要整段销毁重建
        view.setParentCompositionContext(env.compositionContext);
        ViewTreeLifecycleOwner.set(view, env.lifecycleOwner);
        ViewTreeSavedStateRegistryOwner.set(view, env.savedStateRegistryOwner);
        if (env.viewModelStoreOwner != null) {
            ViewTreeViewModelStoreOwner.set(view, env.viewModelStoreOwner);
        }
        content.setContent(view);
        container.addView(view);
        return view;
    }

    /**
     * 清空容器，先销毁里面的 Compose 组合再摘视图。
     *
     * <p>凡是「重挂之前先清一遍」的地方都该走这里。直接 {@code removeAllViews} 只是
     * 把 View 从树上摘下来，组合要等默认策略在 detach 时才收；弹层关掉那条路径上
     * 窗口已经没了，收得更晚。显式销毁可以把 {@code DisposableEffect} 的清理、
     * 选图 launcher 的注销都放在该放的那一拍。
     */
    public static void disposeChildren(@NonNull ViewGroup container) {
        for (int i = container.getChildCount() - 1; i >= 0; i--) {
            View child = container.getChildAt(i);
            if (child instanceof AbstractComposeView) {
                ((AbstractComposeView) child).disposeComposition();
            }
        }
        container.removeAllViews();
    }
}

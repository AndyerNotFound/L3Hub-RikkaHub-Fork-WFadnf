package me.rerere.rikkahub.ui.pages.chat

import android.graphics.Rect
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.slideDurationMillis
import me.rerere.rikkahub.ui.views.chat.NativeSelectMenu
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext
import me.rerere.rikkahub.ui.views.chat.nativeChatTheme

/**
 * 记住一个组件的窗口矩形，喂给 [rememberNativeSelectMenu] 当容器变换的起点。
 *
 * ```kotlin
 * val anchor = rememberSelectMenuAnchor()
 * Box(Modifier.then(anchor.modifier).clickable { expanded = true }) { ... }
 * ```
 *
 * 为什么不直接用 `LocalView.current`：那是整个 Compose 宿主的 View，矩形是全屏的，
 * 容器变换会从整块屏幕缩到菜单 —— 不是「按钮长成菜单」。
 */
internal class SelectMenuAnchor {
    private val bounds = mutableStateOf<Rect?>(null)

    val modifier: Modifier = Modifier.onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInWindow()
        bounds.value = Rect(
            rect.left.toInt(),
            rect.top.toInt(),
            rect.right.toInt(),
            rect.bottom.toInt(),
        )
    }

    internal val value: State<Rect?> get() = bounds
}

@Composable
internal fun rememberSelectMenuAnchor(): SelectMenuAnchor {
    return remember { SelectMenuAnchor() }
}

/**
 * 公用选择菜单的 Compose 入口。
 *
 * 菜单本体是 Java（[NativeSelectMenu]），展开 / 收起走 `MaterialContainerTransform`：
 * 从触发按钮那一小块原地长成整张卡，不是淡入淡出，也不是缩放。
 *
 * ## 为什么不用 M3 的 DropdownMenu
 *
 * 它内部的进出场是 `DropdownMenuContent` 里写死的 scale + alpha
 * （`ExpandedScaleTarget` / `ClosedScaleTarget`），公开签名里没有 enter/exit 参数，
 * 也拿不到它内部那两个 View —— 换不了。
 *
 * ## 用法
 *
 * ```kotlin
 * var expanded by remember { mutableStateOf(false) }
 * val anchor = rememberSelectMenuAnchor()
 *
 * Box(Modifier.then(anchor.modifier).clickable { expanded = true }) { ... }
 *
 * rememberNativeSelectMenu(
 *     expanded = expanded,
 *     onDismiss = { expanded = false },
 *     anchorBounds = anchor.value.value,
 * ) {
 *     addHeader("会话文件夹")
 *     addItem("未归类", null, selected = folderId == null) { onSelect(null) }
 *     addDivider()
 *     addItem("新建文件夹", R.drawable.l3_native_ic_folder) { onCreateFolder() }
 * }
 * ```
 *
 * ## 内容 lambda 里不能调 Composable
 *
 * 它在 `LaunchedEffect` 里执行，那里没有 Composition。`stringResource()` 之类
 * 必须在外面读好再传进来，否则崩。
 *
 * @param expanded 显隐。true 展开，false 收起
 * @param onDismiss 菜单自己关掉时回调（点外面、按返回键、点中某项之后）
 * @param anchorBounds 容器变换的起点矩形（窗口坐标）。为 null 时在安全区域左上显示
 * @param icons 每项的图标，按 [NativeSelectMenu.addItem] 的调用顺序。null 表示该项没有图标。
 *   图标必须是 Compose 的 [ImageVector] —— HugeIcons 的 pathData 在 Java 侧取不到
 * @param content 往菜单里加项
 */
@Composable
internal fun rememberNativeSelectMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    anchorBounds: Rect? = null,
    icons: List<ImageVector?> = emptyList(),
    content: NativeSelectMenu.() -> Unit,
): NativeSelectMenu {
    val context = rememberNativeChatContext()
    val parentComposition = rememberCompositionContext()
    val hostView = LocalView.current
    val hostLifecycleOwner = LocalLifecycleOwner.current
    val hostSavedStateOwner = LocalSavedStateRegistryOwner.current
    val hostViewModelStoreOwner = LocalViewModelStoreOwner.current
    val animationsEnabled = LocalAnimationsEnabled.current
    val duration = slideDurationMillis()
    val latestDismiss = rememberUpdatedState(onDismiss)
    val latestContent = rememberUpdatedState(content)

    val menu = remember(
        context, hostView, parentComposition,
        hostLifecycleOwner, hostSavedStateOwner, hostViewModelStoreOwner,
    ) { NativeSelectMenu(context) }

    // 菜单的强调色跟界面其余部分走同一份运行期调色板。
    //
    // 放在 SideEffect 里而不是直接调用：setTheme 现在会在菜单开着时重建内容
    // （切调色板要重刷颜色），那属于副作用，不该在组合期执行。
    // 每帧都会跑一次，但 setTheme 里先比实例、没换就直接返回。
    val chatTheme = nativeChatTheme()
    SideEffect { menu.setTheme(chatTheme) }

    // 图标走 ComposeView 嵌进 Java 的菜单行：HugeIcons 的 pathData 在 Java 侧取不到
    //
    // Popup 有独立的 Window，图标必须显式继承页面的组合环境及 ViewTree 所有者。
    // 只在图标上设置 owner 仍会触发 windowRecomposer：它从 PopupDecorView 查找
    // lifecycle，而不是从图标查找。指定父组合后就不再为弹窗创建独立的 Recomposer。

    DisposableEffect(menu, icons) {
        menu.setIconBinder(object : NativeSelectMenu.IconBinder {
            override fun hasIcon(index: Int): Boolean = icons.getOrNull(index) != null

            override fun bindIcon(container: ViewGroup, index: Int, tint: Int) {
                val imageVector = icons.getOrNull(index) ?: return
                container.addView(
                    ComposeView(container.context).apply {
                        setParentCompositionContext(parentComposition)
                        setViewTreeLifecycleOwner(hostLifecycleOwner)
                        setViewTreeSavedStateRegistryOwner(hostSavedStateOwner)
                        setViewTreeViewModelStoreOwner(hostViewModelStoreOwner)
                        setContent {
                            Icon(
                                imageVector = imageVector,
                                contentDescription = null,
                                // 危险项是 error 色，其余是次要色 —— 由 Java 侧算好传进来
                                tint = Color(tint),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(1.dp),
                            )
                        }
                    }
                )
            }
        })
        onDispose { menu.setIconBinder(null) }
    }

    // 弹层实际关闭后再同步显隐。点选、点外部和系统返回都从同一个入口通知。
    DisposableEffect(menu) {
        menu.setOnDismissListener { latestDismiss.value() }
        onDispose {
            menu.setOnDismissListener(null)
            menu.dismiss()
        }
    }

    // 展开时重建内容再打开。放在 LaunchedEffect 里而不是 remember 里：
    // remember 的 lambda 在组合阶段执行，而 show() 会动窗口，属于副作用。
    LaunchedEffect(menu, expanded, anchorBounds, animationsEnabled, duration) {
        menu.setAnimationsEnabled(animationsEnabled)
        menu.setTransformDuration(duration)
        if (expanded) {
            menu.clearItems()
            latestContent.value.invoke(menu)
            menu.show(anchorBounds, hostView)
        } else {
            // 走收起动画，不用 dismiss()：那是硬关，观感是「啪」一下没了。
            // 只有点遮罩 / 点菜单项 / 系统返回这三条 Java 内部路径原本才带动画，
            // 从 Compose 侧把开关拨回 false 一直是被漏掉的那一条
            menu.dismissAnimated()
        }
    }

    return menu
}

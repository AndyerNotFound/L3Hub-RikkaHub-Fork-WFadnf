package me.rerere.rikkahub.ui.pages.chat

import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.ui.components.ai.icon
import me.rerere.rikkahub.ui.components.ai.label
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.slideDurationMillis
import me.rerere.rikkahub.ui.views.chat.nativeChatTheme
import me.rerere.rikkahub.ui.views.chat.NativeFloatingMenu
import me.rerere.rikkahub.ui.views.chat.NativeSelectMenu
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext

/**
 * Shortcut entries reuse the native selection-menu row style. The FAB and menu card
 * share a window for the MaterialContainerTransform; Java owns the View transition.
 *
 * @param visible 键盘弹起时传 false：收起按钮，把上方那一条留给内容
 */
@Composable
internal fun NativeFloatingMenuHost(
    items: List<FloatingBarItem>,
    scale: Float,
    visible: Boolean,
    onItemClick: (FloatingBarItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = rememberNativeChatContext()
    val animationsEnabled = LocalAnimationsEnabled.current
    val duration = slideDurationMillis()
    val chatTheme = nativeChatTheme()
    val parentComposition = rememberCompositionContext()
    val lifecycleOwner = LocalLifecycleOwner.current
    val savedStateOwner = LocalSavedStateRegistryOwner.current
    val viewModelStoreOwner = LocalViewModelStoreOwner.current
    val labels = items.map { it.label() }
    val icons: List<ImageVector?> = items.map { it.icon }
    val latestOnItemClick = rememberUpdatedState(onItemClick)

    val iconBinder = remember(icons, parentComposition, lifecycleOwner, savedStateOwner,
            viewModelStoreOwner) {
        object : NativeSelectMenu.IconBinder {
            override fun hasIcon(index: Int): Boolean = icons.getOrNull(index) != null

            override fun bindIcon(container: ViewGroup, index: Int, tint: Int) {
                val image = icons.getOrNull(index) ?: return
                container.addView(ComposeView(container.context).apply {
                    setParentCompositionContext(parentComposition)
                    setViewTreeLifecycleOwner(lifecycleOwner)
                    setViewTreeSavedStateRegistryOwner(savedStateOwner)
                    setViewTreeViewModelStoreOwner(viewModelStoreOwner)
                    setContent {
                        Icon(image, contentDescription = null, tint = Color(tint),
                            modifier = Modifier.fillMaxSize().padding(1.dp))
                    }
                })
            }
        }
    }

    key(context) {
        AndroidView(
            modifier = modifier,
            factory = { NativeFloatingMenu(context) },
            onRelease = { menu -> menu.clearItems() },
            update = { menu ->
                menu.setTheme(chatTheme)
                menu.setMotion(animationsEnabled, duration)
                menu.setScale(scale)
                menu.setVisible(visible)
                menu.setItems(
                    labels,
                    items,
                    items.map { item -> Runnable { latestOnItemClick.value(item) } },
                    iconBinder,
                )
            },
        )
    }
}

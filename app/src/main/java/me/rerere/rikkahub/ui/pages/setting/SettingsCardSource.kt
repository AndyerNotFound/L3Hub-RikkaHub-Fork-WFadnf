package me.rerere.rikkahub.ui.pages.setting

import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import me.rerere.rikkahub.ui.components.ui.pressedGridCardShape
import me.rerere.rikkahub.ui.components.ui.settingsCardBorder

/** 共享元素仍是整张卡的真实 View，但点击、拖动和无障碍入口只交给外层 Compose。 */
@Composable
internal fun SettingsCardSource(
    transitionName: String,
    label: String,
    onClick: (View?) -> Unit,
    content: @Composable () -> Unit,
) {
    val source = remember { mutableStateOf<SettingsCardSnapshotView?>(null) }
    val interactionSource = remember { MutableInteractionSource() }
    val shape = pressedGridCardShape(interactionSource)
    val border = settingsCardBorder()
    val color = MaterialTheme.colorScheme.surfaceContainer
    val snapshot by rememberUpdatedState<@Composable () -> Unit> {
        // 背景和边框也在快照内；外层不重复绘制，系统隐藏共享元素时不会留下空卡。
        Surface(shape = shape, border = border, color = color, content = content)
    }
    Surface(
        onClick = { onClick(source.value) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        shape = shape,
        color = Color.Transparent,
        interactionSource = interactionSource,
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { context ->
                SettingsCardSnapshotView(context) { snapshot() }.also { view ->
                    view.transitionName = transitionName
                    source.value = view
                }
            },
            onRelease = { view ->
                if (source.value === view) source.value = null
                view.disposeComposition()
            },
        )
    }
}

/** 只画非交互内容，不能让 AndroidView 的 pointer interop 抢走 LazyVerticalGrid 的手势。 */
private class SettingsCardSnapshotView(
    context: Context,
    private val content: @Composable () -> Unit,
) : AbstractComposeView(context) {
    init {
        // 外层卡片提供完整标签和点击语义，避免同一卡片出现两份无障碍节点。
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    @Composable
    override fun Content() = content()

    override fun dispatchTouchEvent(event: MotionEvent) = false
}

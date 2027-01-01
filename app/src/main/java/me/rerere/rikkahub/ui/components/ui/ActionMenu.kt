package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.ui.components.SeparateWindowContent

internal val MessageMenuMaxWidth = 300.dp
internal val MessageMenuMargin = 8.dp

/**
 * 菜单浮层底色的不透明下限。
 *
 * 菜单是 Popup 独立窗口，拿不到页面注册过的 haze 源，糊不出背后的内容；
 * 而它底下压着的正是没被糊过的消息正文。着色掉到这条线以下，正文会原样透上来，
 * 整块菜单看着像没有底板。下限之内仍然跟着滑杆走，滑杆不会在菜单上变成死值。
 */
private const val MenuOverlayAlphaFloor = 0.6f

/**
 * 菜单浮层表面。底色跟随「全局特效」档位，与输入框、气泡、顶栏、卡片、抽屉共用同一条路径
 * （[effectSurface]），不再各自铺一层实色。
 *
 * 特效开启时容器自己保持透明，底与着色都交给 [effectSurface]；关闭时原样返回实色，
 * 交给 [Surface] 兜住。两边都不会叠成两倍浓度。
 */
@Composable
internal fun ActionMenuSurface(
    modifier: Modifier,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    SeparateWindowContent {
        val useEffect =
            LocalSettings.current.displaySetting.effectiveBackgroundEffect != BackgroundEffectType.OFF
        Surface(
            modifier =
                modifier.then(
                    if (useEffect) {
                        Modifier.glassSurface(
                            shape = shape,
                            baseColor = color,
                            minAlpha = MenuOverlayAlphaFloor,
                        )
                    } else {
                        Modifier
                    },
                ),
            shape = shape,
            color = if (useEffect) Color.Transparent else color,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            content = content,
        )
    }
}

// 整行都是点击区，按压、悬停和焦点的状态层只由菜单外框裁圆角。
internal val ActionMenuItemShapes = ListItemShapes(
    shape = RectangleShape,
    selectedShape = RectangleShape,
    pressedShape = RectangleShape,
    focusedShape = RectangleShape,
    hoveredShape = RectangleShape,
    draggedShape = RectangleShape,
)

@Composable
internal fun ActionMenuItem(
    label: String,
    icon: ImageVector? = null,
    preview: String? = null,
    destructive: Boolean = false,
    shapes: ListItemShapes = ActionMenuItemShapes,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.fillMaxWidth(),
        shapes = shapes,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (destructive) colors.error else colors.onSurface,
            leadingContentColor = if (destructive) colors.error else colors.onSurfaceVariant,
        ),
        leadingContent = if (icon == null) null else ({ Icon(icon, null) }),
        supportingContent = if (preview == null) null else ({
            Text(preview, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }),
    ) {
        Text(label, maxLines = if (preview == null) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
    }
}

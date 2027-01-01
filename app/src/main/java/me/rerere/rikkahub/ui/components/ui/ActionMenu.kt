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
import dev.chrisbanes.haze.HazeState

internal val MessageMenuMaxWidth = 300.dp
internal val MessageMenuMargin = 8.dp

/** 只使用宿主明确传入的同窗采样源。没有源或关闭特效时保留实色底。 */
@Composable
internal fun ActionMenuSurface(
    modifier: Modifier,
    hazeState: HazeState?,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    val useEffect = canGlassPane(hazeState)
    Surface(
        modifier = if (useEffect) modifier.glassSurface(shape, color, hazeState) else modifier,
        shape = shape,
        color = if (useEffect) Color.Transparent else color,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        content = content,
    )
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

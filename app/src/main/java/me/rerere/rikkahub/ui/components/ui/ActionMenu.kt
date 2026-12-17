package me.rerere.rikkahub.ui.components.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ui.components.SeparateWindowContent

internal val MessageMenuMaxWidth = 300.dp
internal val MessageMenuMargin = 8.dp

@Composable
internal fun ActionMenuSurface(
    modifier: Modifier,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    SeparateWindowContent {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 3.dp,
            shadowElevation = 0.dp,
            content = content,
        )
    }
}

@Composable
internal fun ActionMenuItem(
    index: Int,
    count: Int,
    label: String,
    icon: ImageVector? = null,
    preview: String? = null,
    destructive: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick,
        onLongClick = onLongClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = if (destructive) {
            ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                leadingContentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        } else {
            ListItemDefaults.segmentedColors()
        },
        leadingContent = if (icon == null) null else ({ Icon(icon, null) }),
        supportingContent = if (preview == null) null else ({
            Text(preview, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }),
    ) {
        Text(label, maxLines = if (preview == null) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
    }
}

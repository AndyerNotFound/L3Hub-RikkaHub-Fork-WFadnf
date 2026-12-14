package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp

@Composable
internal fun PianoCardFrame(
    iconName: String,
    description: String,
    title: String,
    groupName: String?,
    modifier: Modifier,
    action: Modifier,
    selected: Boolean,
    shape: Shape,
    background: Color,
    logo: Dp,
    tailInset: Dp = 8.dp,
    drawAttributes: DrawScope.() -> Unit,
    subtitle: (@Composable () -> Unit)?,
    tail: (@Composable RowScope.() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val fill = if (selected) colors.primaryContainer else background
    val foreground = if (selected) colors.onPrimaryContainer else colors.onSurface
    val plate = Modifier
        .background(lerp(fill, foreground, 0.075f).copy(alpha = 0.90f), RoundedCornerShape(6.dp))
        .padding(horizontal = 6.dp, vertical = 1.dp)
    Surface(
        modifier = modifier,
        shape = shape,
        color = Color.Transparent,
        contentColor = foreground,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().drawWithCache {
                val end = logo.toPx()
                val gradient = Brush.horizontalGradient(
                    colors = listOf(fill.copy(alpha = 0f), fill),
                    startX = if (layoutDirection == LayoutDirection.Ltr) end * 0.35f else size.width - end * 0.35f,
                    endX = if (layoutDirection == LayoutDirection.Ltr) end else size.width - end,
                )
                onDrawBehind {
                    drawRect(gradient)
                    drawAttributes()
                }
            }.padding(end = if (tail == null) 0.dp else tailInset),
        ) {
            Row(
                modifier = Modifier.weight(1f).then(action)
                    .semantics { this.selected = selected },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutoAIIcon(
                    name = iconName,
                    modifier = Modifier.size(logo).semantics { contentDescription = description },
                    color = Color.Transparent,
                )
                Column(
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        modifier = plate,
                        text = title.ifBlank { iconName },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!groupName.isNullOrBlank()) {
                        Text(
                            modifier = plate,
                            text = groupName,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (subtitle != null) {
                        Box(modifier = plate) { subtitle() }
                    }
                }
            }
            if (tail != null) {
                Row(modifier = Modifier.background(fill.copy(alpha = 0.88f), RoundedCornerShape(14.dp))) {
                    tail()
                }
            }
        }
    }
}

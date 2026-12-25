package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.theme.separationBorder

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
    tailInset: Dp,
    drawAttributes: DrawScope.() -> Unit,
    subtitle: (@Composable () -> Unit)?,
    tail: (@Composable RowScope.() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val fill = if (selected) colors.primaryContainer else background
    val foreground = if (selected) colors.onPrimaryContainer else colors.onSurface
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = fill,
        border = separationBorder(containerColor = fill),
        contentColor = foreground,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().then(action).heightIn(min = 56.dp)
                .semantics { this.selected = selected }
                .drawBehind(drawAttributes)
                .padding(start = 8.dp, end = if (tail == null) tailInset else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AutoAIIcon(
                name = iconName,
                modifier = Modifier.size(32.dp).semantics { contentDescription = description },
                color = Color.Transparent,
            )
            Column(Modifier.weight(1f).padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                Text(
                    text = title.ifBlank { iconName },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!groupName.isNullOrBlank()) {
                    Text(
                        text = groupName,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                subtitle?.invoke()
            }
            if (tail != null) Row(content = tail)
        }
    }
}

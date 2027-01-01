package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.contextUsagePercent

/** 顶栏只占一个操作位。缺少实测值或 MAX 时仍能看历史账单，不伪造 0%。 */
@Composable
internal fun ChatUsageButton(
    usage: FabUsage?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onShowStats: () -> Unit,
) {
    val label = stringResource(if (expanded) R.string.chat_quota_bar_collapse else R.string.chat_quota_bar_expand)
    val title = stringResource(R.string.usage_conversation)
    Row(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "$title · $label",
                onClick = onToggle,
                onLongClickLabel = stringResource(R.string.stats_page_title),
                onLongClick = onShowStats,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        val level = usage?.fraction
        if (usage != null && level != null && usage.input != null) {
            val color = usage.accent()
            CircularProgressIndicator(
                progress = { level },
                modifier = Modifier.size(18.dp).clearAndSetSemantics {},
                color = color,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                strokeWidth = 2.5.dp,
            )
            Text(
                text = "${contextUsagePercent(usage.input, usage.limit)}%",
                color = color,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        } else {
            Icon(HugeIcons.ChartColumn, contentDescription = title, modifier = Modifier.size(22.dp))
        }
    }
}

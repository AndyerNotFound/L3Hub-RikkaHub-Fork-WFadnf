package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.Tag

/** 归属标识独立于运行状态，不占用置顶、审批或生成中的图标位。 */
@Composable
internal fun SubAgentBadge() {
    Tag(modifier = Modifier.padding(end = 6.dp)) {
        Text(stringResource(R.string.sub_agent_badge), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

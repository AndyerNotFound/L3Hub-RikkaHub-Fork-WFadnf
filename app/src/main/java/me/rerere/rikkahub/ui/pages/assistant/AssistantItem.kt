package me.rerere.rikkahub.ui.pages.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.AvatarContent
import me.rerere.rikkahub.ui.components.ui.ExpressiveGridCard
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.components.ui.settingsCardBorder
import me.rerere.rikkahub.ui.style.Card
import me.rerere.rikkahub.ui.theme.CustomColors

/** 助手列表和首页卡片布局共用同一开关；卡片视图仍复用同一组详情与次级操作。 */
@Composable
internal fun AssistantItem(
    assistant: Assistant,
    tags: List<String>,
    memoryCount: Int,
    canDelete: Boolean,
    cardLayout: Boolean,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val assistantName = assistant.name.ifBlank {
        stringResource(R.string.assistant_page_default_assistant)
    }
    val actions = listOf(
        ItemAction(
            text = stringResource(R.string.assistant_page_clone),
            icon = HugeIcons.Copy01,
            onClick = onCopy,
        ),
        ItemAction(
            text = stringResource(R.string.assistant_page_delete),
            icon = HugeIcons.Delete01,
            destructive = true,
            enabled = canDelete,
            onClick = onDelete,
        ),
    )

    if (cardLayout) {
        ExpressiveGridCard(
            onClick = onEdit,
            modifier = modifier.fillMaxWidth(),
            border = settingsCardBorder(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 168.dp)
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AssistantAvatar(assistant, assistantName)
                    ItemActionMenu(actions)
                }
                Text(
                    text = assistantName,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                AssistantLabels(tags, memoryCount.takeIf { assistant.enableMemory }, centered = true)
            }
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            onClick = onEdit,
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = CustomColors.listItemColors.containerColor,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistantAvatar(assistant, assistantName)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = assistantName,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AssistantLabels(tags, memoryCount.takeIf { assistant.enableMemory }, centered = false)
                }
                ItemActionMenu(actions)
            }
        }
    }
}

@Composable
private fun AssistantAvatar(assistant: Assistant, name: String) {
    // 用卡片本身的点击和长按语义，头像不再额外占用一个焦点。
    Surface(
        modifier = Modifier.size(48.dp).clearAndSetSemantics { },
        shape = CircleShape,
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        AvatarContent(name, assistant.avatar)
    }
}

@Composable
private fun AssistantLabels(tags: List<String>, memoryCount: Int?, centered: Boolean) {
    if (memoryCount == null && tags.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (centered) {
            Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(8.dp)
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (memoryCount != null) {
            Tag(type = TagType.SUCCESS) {
                Text(
                    text = stringResource(R.string.assistant_page_memory_count, memoryCount),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        tags.take(2).forEach { name ->
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text(
                    text = name,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (tags.size > 2) {
            Text(
                text = "+${tags.size - 2}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

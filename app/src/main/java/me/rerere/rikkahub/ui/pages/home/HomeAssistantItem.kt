package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Edit03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.AvatarContent
import me.rerere.rikkahub.ui.components.ui.ExpressiveGridCard
import me.rerere.rikkahub.ui.components.ui.settingsCardBorder
import me.rerere.rikkahub.ui.pages.assistant.AssistantCardCorner
import me.rerere.rikkahub.ui.pages.assistant.assistantCardBounds

@Composable
internal fun HomeAssistantItem(
    assistant: Assistant,
    settings: Settings,
    cardLayout: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }
    val model = settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
    val modelName = model?.let { it.displayName.ifBlank { it.modelId } }.orEmpty()
        .ifBlank { stringResource(R.string.chat_page_details_no_model) }

    // 头像不单独处理手势，点按开聊、长按拖排都交给整项。
    val avatar: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.size(40.dp).clearAndSetSemantics { },
            shape = assistant.expressiveShape().toShape(),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            AvatarContent(name, assistant.avatar)
        }
    }
    val edit: @Composable () -> Unit = {
        FilledTonalIconButton(
            onClick = onEdit,
            shapes = IconButtonDefaults.shapes(),
            // 先留出 48dp 触控区，再缩小可见按钮。
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(IconButtonDefaults.extraSmallContainerSize()),
        ) {
            Icon(
                imageVector = HugeIcons.Edit03,
                contentDescription = stringResource(R.string.home_page_edit_assistant, name),
                modifier = Modifier.size(20.dp),
            )
        }
    }
    if (!cardLayout) {
        ListItem(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            leadingContent = avatar,
            trailingContent = edit,
            supportingContent = { Text(modelName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        ) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }

    ExpressiveGridCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().assistantCardBounds(assistant.id.toString()),
        border = settingsCardBorder(),
        restingCorner = AssistantCardCorner,
    ) {
        // 默认行高 4 + 48 + 20 + 16 + 8 = 96dp，大字时让两行文字自然撑高。
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 4.dp, bottom = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                avatar()
                edit()
            }
            Text(
                text = name,
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                style = MaterialTheme.typography.titleSmallEmphasized,
                textAlign = TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = modelName,
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

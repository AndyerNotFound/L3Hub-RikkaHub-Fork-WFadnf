package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Edit03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.AvatarContent

@Composable
internal fun HomeAssistantItem(
    assistant: Assistant,
    settings: Settings,
    onClick: (ContainerSource) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember(assistant.id) { ContainerSource() }
    val name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }
    val model = settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
    val modelName = model?.let { it.displayName.ifBlank { it.modelId } }.orEmpty()
        .ifBlank { stringResource(R.string.chat_page_details_no_model) }

    // 头像不单独处理手势，点按开聊、长按拖排都交给整项。
    val avatar: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.size(48.dp).clearAndSetSemantics { },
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
    ListItem(
        onClick = { onClick(source) },
        modifier = modifier.fillMaxWidth().then(source.modifier),
        shapes = ListItemDefaults.shapes(
            shape = RectangleShape,
            pressedShape = RectangleShape,
            focusedShape = RectangleShape,
            hoveredShape = RectangleShape,
            draggedShape = RectangleShape,
        ),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = avatar,
        trailingContent = edit,
        supportingContent = { Text(modelName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    ) {
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

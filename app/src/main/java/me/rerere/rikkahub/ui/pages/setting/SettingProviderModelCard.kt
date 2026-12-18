package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ai.ModelPianoCard
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.components.RikkaConfirmDialog

@Composable
internal fun ModelCard(
    model: Model,
    provider: ProviderSetting,
    modifier: Modifier = Modifier,
    // 这一条模型绑的 Key / 账号分组名，不分组的提供商为 null
    keyGroupLabel: String? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onSelectionToggle: () -> Unit = {},
    onDelete: () -> Unit,
    onOpenEditor: () -> Unit,
) {
    var showDeleteDialog by remember { mutableStateOf(false) }

    ModelPianoCard(
        model = model,
        provider = provider,
        title = model.displayName,
        groupName = keyGroupLabel,
        modifier = modifier,
        action = Modifier.clickable(onClick = if (selectionMode) onSelectionToggle else onOpenEditor),
        background = CustomColors.listItemColors.containerColor,
    ) {
        if (selectionMode) {
            Checkbox(checked = selected, onCheckedChange = { onSelectionToggle() })
        } else {
            ItemActionMenu(
                actions = listOf(
                    ItemAction(
                        text = stringResource(R.string.delete),
                        icon = HugeIcons.Delete01,
                        destructive = true,
                        onClick = { showDeleteDialog = true },
                    ),
                )
            )
        }
    }

    RikkaConfirmDialog(
        show = showDeleteDialog,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showDeleteDialog = false
            onDelete()
        },
        onDismiss = { showDeleteDialog = false },
    ) {
        Text(stringResource(R.string.common_delete_confirm_message, model.displayName))
    }
}

package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Pin
import me.rerere.hugeicons.stroke.PinOff
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec

@Composable
internal fun ConversationToggle(checked: Boolean, onToggle: () -> Unit) {
    val label = stringResource(R.string.chat_page_select_multiple)
    FilledTonalIconToggleButton(
        checked = checked,
        onCheckedChange = { onToggle() },
        modifier = Modifier.size(48.dp).semantics { contentDescription = label },
    ) {
        if (checked) Icon(HugeIcons.Tick01, null)
    }
}

private class MenuAction(
    val label: Int,
    val icon: @Composable () -> Unit,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val perform: () -> Unit,
)

@Composable
private fun ActionMenu(expanded: Boolean, dismiss: () -> Unit, buildGroups: MutableList<List<MenuAction>>.() -> Unit) {
    DropdownMenuPopup(expanded = expanded, onDismissRequest = dismiss) {
        val groups = buildList(buildGroups)
        groups.forEachIndexed { groupIndex, actions ->
            if (groupIndex > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            DropdownMenuGroup(shadowElevation = 0.dp, shapes = MenuDefaults.groupShape(groupIndex, groups.size)) {
                actions.forEachIndexed { index, action ->
                    val error = MaterialTheme.colorScheme.error
                    DropdownMenuItem(
                        text = { Text(stringResource(action.label)) },
                        leadingIcon = action.icon,
                        enabled = action.enabled,
                        shape = MenuDefaults.itemShape(index, actions.size).shape,
                        colors = if (action.destructive) {
                            MenuDefaults.itemColors(textColor = error, leadingIconColor = error)
                        } else MenuDefaults.itemColors(),
                        onClick = {
                            dismiss()
                            action.perform()
                        },
                    )
                }
            }
        }
    }
}

private fun pinAction(batch: ConversationBatch, onPin: (Conversation) -> Unit) = MenuAction(
    if (batch.pinned) R.string.unpin_chat else R.string.pin_chat,
    {
        Crossfade(batch.pinned, animationSpec = rememberEffectsSpec(), label = "pinAction") { pinned ->
            Icon(if (pinned) HugeIcons.PinOff else HugeIcons.Pin, null)
        }
    },
) { batch.pinChanges().forEach(onPin) }

private fun archiveAction(batch: ConversationBatch, blocked: Boolean, onArchive: (Conversation) -> Unit) = MenuAction(
    archiveActionLabel(batch.archived, blocked),
    {
        Crossfade(batch.archived, animationSpec = rememberEffectsSpec(), label = "archiveAction") { archived ->
            ArchiveMenuIcon(archived)
        }
    },
    enabled = !blocked,
) { batch.archiveChanges().forEach(onArchive) }

private fun moveAction(batch: ConversationBatch, selection: ConversationSelection) =
    MenuAction(R.string.chat_page_move_to_folder, { Icon(HugeIcons.Folder01, null) }, batch.movable) {
        selection.request(ConversationRequest.Folder, batch)
    }

private fun deleteAction(batch: ConversationBatch, selection: ConversationSelection) =
    MenuAction(R.string.chat_page_delete, { Icon(HugeIcons.Delete01, null) }, destructive = true) {
        selection.request(ConversationRequest.Delete, batch)
    }

@Composable
internal fun ConversationMenu(
    expanded: Boolean,
    conversation: Conversation,
    generating: Boolean,
    selection: ConversationSelection,
    onDismiss: () -> Unit,
    onPin: (Conversation) -> Unit,
    onArchive: (Conversation) -> Unit,
    onRegenerate: (Conversation) -> Unit,
) {
    ActionMenu(expanded, onDismiss) {
        val batch = ConversationBatch(listOf(conversation))
        add(listOf(
            MenuAction(R.string.chat_page_select_multiple, { Icon(HugeIcons.Tick01, null) }) { selection.toggle(conversation) },
            pinAction(batch, onPin),
            archiveAction(batch, generating && !batch.archived, onArchive),
        ))
        if (batch.movable) {
            add(listOf(
                MenuAction(R.string.chat_page_rename, { Icon(HugeIcons.PencilEdit01, null) }) {
                    selection.request(ConversationRequest.Rename, batch)
                },
                MenuAction(R.string.chat_page_regenerate_title, { Icon(HugeIcons.Refresh01, null) }) {
                    onRegenerate(conversation)
                },
            ))
            add(listOf(moveAction(batch, selection)))
        }
        add(listOf(deleteAction(batch, selection)))
    }
}

@Composable
private fun ActionButton(action: MenuAction, after: () -> Unit = {}) {
    val label = stringResource(action.label)
    IconButton(
        enabled = action.enabled,
        modifier = Modifier.semantics { contentDescription = label },
        onClick = {
            action.perform()
            after()
        },
    ) { action.icon() }
}

@Composable
internal fun ConversationSelectionBar(
    selection: ConversationSelection,
    generating: Collection<Uuid>,
    onPin: (Conversation) -> Unit,
    onArchive: (Conversation) -> Unit,
    batch: ConversationBatch? = selection.batch,
) {
    batch ?: return
    BackHandler(enabled = selection.active && selection.pending == null, onBack = selection::clear)
    var expanded by remember { mutableStateOf(false) }
    val pin = pinAction(batch, onPin)
    val archive = archiveAction(batch, batch.blockedBy(generating), onArchive)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 340.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = selection::clear) {
                Icon(HugeIcons.Cancel01, stringResource(R.string.chat_page_cancel))
            }
            Text(
                stringResource(R.string.chat_page_selected_count, batch.rows.size),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val move = moveAction(batch, selection)
            if (compact) {
                Box {
                    IconButton(onClick = { expanded = true }) {
                        Icon(HugeIcons.MoreVertical, stringResource(R.string.more_options))
                    }
                    ActionMenu(expanded && selection.active, { expanded = false }) {
                        add(listOf(MenuAction(pin.label, pin.icon) {
                            pin.perform()
                            selection.clear()
                        }))
                        add(listOf(move))
                    }
                }
            } else {
                ActionButton(pin, selection::clear)
                ActionButton(move)
            }
            ActionButton(archive, selection::clear)
            ActionButton(deleteAction(batch, selection))
        }
    }
}

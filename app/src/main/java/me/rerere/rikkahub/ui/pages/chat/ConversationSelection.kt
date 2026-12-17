package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Conversation

internal enum class ConversationRequest { Folder, Delete, Rename }

internal data class PendingConversationAction(val action: ConversationRequest, val batch: ConversationBatch)

internal data class ConversationBatch(val rows: List<Conversation>) {
    init { require(rows.isNotEmpty()) }

    // 混选时只补齐未置顶 / 未归档项；全部命中才执行反向操作。
    val pinned = rows.all { it.isPinned }
    val archived = rows.all { it.isArchived }
    val movable = rows.none { it.isArchived }
    val commonLocation = rows.first().takeIf { first ->
        rows.all { it.assistantId == first.assistantId && it.folderId == first.folderId }
    }

    fun blockedBy(generating: Collection<Uuid>) = rows.any { !it.isArchived && it.id in generating }
    fun pinChanges() = rows.filter { it.isPinned == pinned }
    fun archiveChanges() = rows.filter { it.isArchived == archived }
}

internal class ConversationSelection {
    val folderPicker = ChatFolderPickerState()
    private val selected = mutableStateMapOf<Uuid, Conversation>()
    val active get() = selected.isNotEmpty()
    val batch get() = if (active) ConversationBatch(selected.values.toList()) else null
    var pending by mutableStateOf<PendingConversationAction?>(null)
        private set

    operator fun contains(id: Uuid) = id in selected

    fun toggle(row: Conversation) {
        if (selected.remove(row.id) == null) selected[row.id] = row
    }

    fun refresh(items: List<ConversationListItem>, hidden: Set<Uuid> = emptySet(), prune: Boolean = false) {
        if (!active) return
        val current = items.asSequence().mapNotNull { (it as? ConversationListItem.Item)?.conversation }
            .filter { it.id in selected }.associateBy { it.id }
        for (id in selected.keys.toList()) {
            val row = current[id]
            when {
                id in hidden || (prune && row == null) -> selected.remove(id)
                row != null && row != selected[id] -> selected[id] = row
            }
        }
    }

    fun request(action: ConversationRequest, targets: ConversationBatch) {
        pending = PendingConversationAction(action, targets)
        if (action == ConversationRequest.Folder) folderPicker.open()
    }

    fun dismiss() {
        folderPicker.dismiss()
        pending = null
    }
    fun clear() {
        dismiss()
        selected.clear()
    }
}

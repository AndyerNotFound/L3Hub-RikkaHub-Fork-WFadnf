package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
data class ConversationEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("assistant_id", defaultValue = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e")
    val assistantId: String,
    @ColumnInfo("title")
    val title: String,
    @ColumnInfo("nodes")
    val nodes: String,
    @ColumnInfo("create_at")
    val createAt: Long,
    @ColumnInfo("update_at")
    val updateAt: Long,
    @ColumnInfo("suggestions", defaultValue = "[]")
    val chatSuggestions: String,
    @ColumnInfo("is_pinned", defaultValue = "0")
    val isPinned: Boolean,
    @ColumnInfo("custom_system_prompt", defaultValue = "")
    val customSystemPrompt: String = "",
    @ColumnInfo("mode_injection_ids", defaultValue = "[]")
    val modeInjectionIds: String = "[]",
    @ColumnInfo("lorebook_ids", defaultValue = "[]")
    val lorebookIds: String = "[]",
    @ColumnInfo("workspace_cwd", defaultValue = "")
    val workspaceCwd: String = "",
    @ColumnInfo("workspace_cwds", defaultValue = "")
    val workspaceCwds: String = "",
    @ColumnInfo("folder_id", defaultValue = "")
    val folderId: String = "",
    @ColumnInfo("config", defaultValue = "")
    val config: String = "",
    @ColumnInfo("parent_conversation_id", defaultValue = "")
    val parentConversationId: String = "",
    @ColumnInfo("sub_agent_task", defaultValue = "")
    val subAgentTask: String = "",
    @ColumnInfo("sub_agent_state", defaultValue = "")
    val subAgentState: String = "",
    @ColumnInfo("todos", defaultValue = "")
    val todos: String = "",
    // 归档标记：DB 40 起有这一列（旧线建的库已经是 41）。这棵树上还没有归档入口，
    // 先让实体认下列，Room 校验才不会因为「多一列」报错。
    @ColumnInfo("is_archived", defaultValue = "0")
    val isArchived: Boolean = false,
)

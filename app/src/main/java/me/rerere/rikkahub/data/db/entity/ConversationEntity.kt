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
    // 子代理任务摘要与运行状态；两列早已在数据库中，直接复用不触发 schema 变更。
    @ColumnInfo("sub_agent_task", defaultValue = "")
    val subAgentTask: String = "",
    @ColumnInfo("sub_agent_state", defaultValue = "")
    val subAgentState: String = "",
    @ColumnInfo("todos", defaultValue = "")
    val todos: String = "",
    // 旧安全分支的 DB 40/41 已经有这一列。实体必须认下它，Room 才能直接打开这些库。
    @ColumnInfo("is_archived", defaultValue = "0")
    val isArchived: Boolean = false,
    // 最后一条消息的摘要，保存会话时从消息里算出来，会话列表直接读它，不用加载消息
    @ColumnInfo("preview", defaultValue = "")
    val preview: String = "",
    // 会话绑定的工作区文件夹（workspaceId -> 绝对路径集合的 JSON）。
    // 声明在末尾：迁移用 ALTER TABLE 追加列也落在末尾，保证 Room 新建库与迁移库列序一致，
    // 按位置的备份合并不会被这一列错位。
    @ColumnInfo("workspace_folder_bindings", defaultValue = "")
    val workspaceFolderBindings: String = "",
)

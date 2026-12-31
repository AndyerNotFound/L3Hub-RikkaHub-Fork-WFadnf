package me.rerere.rikkahub.data.db.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.repository.ConversationFolderRef
import me.rerere.rikkahub.data.repository.FolderLatestActivity
import me.rerere.rikkahub.data.repository.LightConversationEntity

@Dao
interface ConversationDAO {
    @Query("SELECT * FROM conversationentity ORDER BY is_pinned DESC, update_at DESC")
    fun getAll(): Flow<List<ConversationEntity>>

    @Query("""SELECT EXISTS(SELECT 1 FROM conversationentity
        WHERE assistant_id IN (:assistantIds)
          AND (:showSubAgents OR parent_conversation_id = '')
          AND (CASE WHEN :created THEN create_at ELSE update_at END) < :start)""")
    fun hasOlderChats(created: Boolean, start: Long, assistantIds: List<String>, showSubAgents: Boolean): Flow<Boolean>

    @Query("""SELECT assistant_id FROM conversationentity WHERE :showSubAgents OR parent_conversation_id = ''
        ORDER BY update_at DESC, create_at DESC LIMIT 1""")
    fun getLatestConversationAssistantId(showSubAgents: Boolean): Flow<String?>

    @Query(
        """SELECT assistant_id
            FROM conversationentity
            WHERE :showSubAgents OR parent_conversation_id = ''
            GROUP BY assistant_id
            ORDER BY MAX(is_pinned) DESC,
                CASE WHEN :ascending THEN
                    COALESCE(
                        MIN(CASE WHEN is_pinned = 1 THEN CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END END),
                        MIN(CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END)
                    )
                END ASC,
                CASE WHEN NOT :ascending THEN
                    COALESCE(
                        MAX(CASE WHEN is_pinned = 1 THEN CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END END),
                        MAX(CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END)
                    )
                END DESC,
                assistant_id ASC"""
    )
    fun getAssistantIdsByConversationOrder(
        sortByCreateTime: Boolean,
        ascending: Boolean,
        showSubAgents: Boolean,
    ): Flow<List<String>>

    @Query("""SELECT id, assistant_id AS assistantId FROM conversationentity
        WHERE is_archived = 0 AND id IN (:ids) AND (:showSubAgents OR parent_conversation_id = '')""")
    fun observeUnarchivedOwners(ids: List<String>, showSubAgents: Boolean): Flow<List<ConversationOwner>>

    @Query(
        """SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived,
            create_at as createAt, update_at as updateAt, folder_id as folderId, preview,
            parent_conversation_id AS parentConversationId
            FROM (
                SELECT c.*, f.name AS folder_name,
                    CASE WHEN :sortByCreateTime THEN c.create_at ELSE c.update_at END AS stamp
                FROM conversationentity c
                LEFT JOIN conversation_folder f ON :byFolder AND f.id = c.folder_id
                WHERE c.assistant_id IN (:assistantIds)
                  AND (:showSubAgents OR c.parent_conversation_id = '')
                  AND (:folderId IS NULL OR c.folder_id = :folderId)
                  AND (:unreadOnly = 0 OR c.id IN (:unreadIds))
            )
            WHERE stamp >= :start AND stamp < :endExclusive
            ORDER BY is_pinned DESC,
                CASE WHEN :ascending THEN folder_name END COLLATE NOCASE ASC,
                CASE WHEN NOT :ascending THEN folder_name END COLLATE NOCASE DESC,
                CASE WHEN :byFolder AND :ascending THEN folder_id END ASC,
                CASE WHEN :byFolder AND NOT :ascending THEN folder_id END DESC,
                CASE WHEN :ascending THEN stamp END ASC, stamp DESC, id"""
    )
    fun getAllPaging(
        sortByCreateTime: Boolean,
        assistantIds: List<String>,
        folderId: String?,
        unreadOnly: Boolean,
        unreadIds: List<String>,
        showSubAgents: Boolean,
        start: Long,
        endExclusive: Long,
        byFolder: Boolean,
        ascending: Boolean,
    ): PagingSource<Int, LightConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, update_at DESC")
    fun getConversationsOfAssistant(assistantId: String): Flow<List<ConversationEntity>>

    @Query("SELECT title FROM conversationentity WHERE assistant_id = :assistantId")
    suspend fun getTitlesOfAssistant(assistantId: String): List<String>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived, create_at as createAt, update_at as updateAt, folder_id as folderId, preview, parent_conversation_id AS parentConversationId FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, update_at DESC"
    )
    fun getConversationsOfAssistantPaging(assistantId: String): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived, create_at as createAt, update_at as updateAt, folder_id as folderId, preview, parent_conversation_id AS parentConversationId FROM conversationentity WHERE assistant_id = :assistantId AND folder_id = '' ORDER BY is_pinned DESC, CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END DESC"
    )
    fun getUnfiledConversationsOfAssistantPaging(
        assistantId: String,
        sortByCreateTime: Boolean,
    ): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived, create_at as createAt, update_at as updateAt, folder_id as folderId, preview, parent_conversation_id AS parentConversationId FROM conversationentity WHERE assistant_id = :assistantId AND folder_id = :folderId ORDER BY is_pinned DESC, CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END DESC"
    )
    fun getConversationsOfFolderPaging(
        assistantId: String,
        folderId: String,
        sortByCreateTime: Boolean,
    ): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT * FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, update_at DESC LIMIT :limit"
    )
    suspend fun getRecentConversationsOfAssistant(assistantId: String, limit: Int): List<ConversationEntity>

    // 文件夹排序只看每个分组里最新一条会话的时间，不必把会话整份读出来
    @Query(
        "SELECT folder_id AS folderId, MAX(update_at) AS latestAt FROM conversationentity " +
            "WHERE assistant_id = :assistantId AND is_archived = 0 AND folder_id != '' GROUP BY folder_id"
    )
    fun getFolderLatestActivity(assistantId: String): Flow<List<FolderLatestActivity>>

    // 竖向分组要一次拿到全部会话才能按文件夹归堆；只取清单列，不碰 nodes
    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived, create_at as createAt, update_at as updateAt, folder_id as folderId, preview, parent_conversation_id AS parentConversationId FROM conversationentity WHERE assistant_id = :assistantId ORDER BY is_pinned DESC, CASE WHEN :sortByCreateTime THEN create_at ELSE update_at END DESC"
    )
    fun getLightConversationsOfAssistant(
        assistantId: String,
        sortByCreateTime: Boolean,
    ): Flow<List<LightConversationEntity>>

    @Query(
        "SELECT * FROM conversationentity WHERE title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC"
    )
    fun searchConversations(searchText: String): Flow<List<ConversationEntity>>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived, create_at as createAt, update_at as updateAt, folder_id as folderId, preview, parent_conversation_id AS parentConversationId FROM conversationentity WHERE title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC"
    )
    fun searchConversationsPaging(searchText: String): PagingSource<Int, LightConversationEntity>

    @Query(
        "SELECT * FROM conversationentity WHERE assistant_id = :assistantId AND title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC"
    )
    fun searchConversationsOfAssistant(assistantId: String, searchText: String): Flow<List<ConversationEntity>>

    @Query(
        "SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived, create_at as createAt, update_at as updateAt, folder_id as folderId, preview, parent_conversation_id AS parentConversationId FROM conversationentity WHERE assistant_id = :assistantId AND title LIKE '%' || :searchText || '%' ORDER BY is_pinned DESC, update_at DESC"
    )
    fun searchConversationsOfAssistantPaging(
        assistantId: String,
        searchText: String
    ): PagingSource<Int, LightConversationEntity>

    @Query("SELECT * FROM conversationentity WHERE id = :id")
    fun getConversationFlowById(id: String): Flow<ConversationEntity?>

    @Query("SELECT id FROM conversationentity")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM conversationentity WHERE id = :id")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM conversationentity WHERE id = :id)")
    suspend fun existsById(id: String): Boolean

    /** 直接子代理列表：只取列表需要的轻量列，不加载 nodes 消息 JSON。 */
    @Query(
        """SELECT id, assistant_id as assistantId, title, is_pinned as isPinned, is_archived as isArchived,
            create_at as createAt, update_at as updateAt, folder_id as folderId, preview,
            sub_agent_task as subAgentTask, sub_agent_state as subAgentState
            FROM conversationentity WHERE parent_conversation_id = :parentId AND is_archived = 0 ORDER BY create_at ASC"""
    )
    suspend fun getChildSummaries(parentId: String): List<SubAgentSummaryRow>

    /** 只观察当前树的轻量摘要。归档分支不向下穿透；旧数据成环时不能将根再次挂入树。 */
    @Query(
        """WITH RECURSIVE branches(id, depth) AS (
            SELECT :rootId, 0
            UNION ALL
            SELECT c.id, b.depth + 1
            FROM conversationentity c JOIN branches b ON c.parent_conversation_id = b.id
            WHERE b.depth < :maxDepth AND c.is_archived = 0 AND c.id != :rootId
        )
        SELECT c.id, c.parent_conversation_id AS parentConversationId, c.assistant_id AS assistantId,
            c.title, c.sub_agent_task AS subAgentTask, c.sub_agent_state AS subAgentState, c.update_at AS updateAt,
            c.config
        FROM branches b JOIN conversationentity c ON c.id = b.id
        WHERE b.depth > 0 ORDER BY c.create_at, c.id"""
    )
    fun observeTaskBranches(rootId: String, maxDepth: Int): Flow<List<TaskBranchRow>>

    /** 指定 id 的父子关系链，用于校验调用方有没有权限操作目标子代理与计算层数 */
    @Query("SELECT id, parent_conversation_id as parentConversationId FROM conversationentity WHERE id IN (:ids)")
    suspend fun getParentLinks(ids: List<String>): List<ParentLinkRow>

    /** 只取分组和父会话归属，解析工作区绑定时用，不加载消息树 */
    @Query(
        "SELECT folder_id AS folderId, parent_conversation_id AS parentConversationId FROM conversationentity WHERE id = :id"
    )
    suspend fun getFolderRef(id: String): ConversationFolderRef?

    @Insert
    suspend fun insert(conversation: ConversationEntity)

    @Update
    suspend fun update(conversation: ConversationEntity)

    @Delete
    suspend fun delete(conversation: ConversationEntity)

    @Query("UPDATE conversationentity SET nodes = '[]' WHERE id = :id")
    suspend fun resetConversationNodes(id: String)

    @Query("DELETE FROM conversationentity WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM conversationentity")
    suspend fun deleteAll()

    @Query("SELECT * FROM conversationentity WHERE is_pinned = 1 ORDER BY update_at DESC")
    fun getPinnedConversations(): Flow<List<ConversationEntity>>

    @Query("UPDATE conversationentity SET is_archived = :archived WHERE id = :id")
    suspend fun updateArchiveStatus(id: String, archived: Boolean): Int

    @Query("UPDATE conversationentity SET is_pinned = :isPinned WHERE id = :id")
    suspend fun updatePinStatus(id: String, isPinned: Boolean)

    @Query("UPDATE conversationentity SET assistant_id = :assistantId, folder_id = :folderId WHERE id = :id")
    suspend fun updateAssistantAndFolder(id: String, assistantId: String, folderId: String)

    @Query("UPDATE conversationentity SET folder_id = :folderId WHERE id = :id AND is_archived = 0")
    suspend fun updateFolderId(id: String, folderId: String)

    @Query("UPDATE conversationentity SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE conversationentity SET custom_system_prompt = :customSystemPrompt WHERE id = :id")
    suspend fun updateCustomSystemPrompt(id: String, customSystemPrompt: String)

    @Query("UPDATE conversationentity SET suggestions = :chatSuggestions WHERE id = :id")
    suspend fun updateChatSuggestions(id: String, chatSuggestions: String)

    @Query("UPDATE conversationentity SET todos = :todos WHERE id = :id AND is_archived = 0")
    suspend fun updateTodos(id: String, todos: String)

    /** 加载旧清单时只在该列未被修改的情况下补 ID，不能用读到的快照盖掉新状态。 */
    @Query("UPDATE conversationentity SET todos = :todos WHERE id = :id AND todos = :expectedTodos")
    suspend fun updateTodosIfCurrent(id: String, expectedTodos: String, todos: String): Int

    @Query(
        "UPDATE conversationentity SET config = :config, mode_injection_ids = :modeInjectionIds, lorebook_ids = :lorebookIds, workspace_cwd = :workspaceCwd, workspace_cwds = :workspaceCwds, workspace_folder_bindings = :workspaceFolderBindings WHERE id = :id"
    )
    suspend fun updateConfig(
        id: String,
        config: String,
        modeInjectionIds: String,
        lorebookIds: String,
        workspaceCwd: String,
        workspaceCwds: String,
        workspaceFolderBindings: String,
    )

    @Query("UPDATE conversationentity SET folder_id = '' WHERE folder_id = :folderId")
    suspend fun clearFolder(folderId: String)

    @Query("SELECT COUNT(*) FROM conversationentity")
    suspend fun countAll(): Int

    @Query("SELECT assistant_id AS assistantId, COUNT(*) AS count FROM conversationentity GROUP BY assistant_id")
    suspend fun countByAssistant(): List<AssistantConversationCount>

    @Query(
        "SELECT strftime('%Y-%m-%d', create_at/1000, 'unixepoch', 'localtime') AS day, " +
            "COUNT(*) AS count " +
            "FROM conversationentity " +
            "WHERE create_at >= :startMillis " +
            "GROUP BY day"
    )
    suspend fun getConversationCountPerDay(startMillis: Long): List<ConversationDayCount>
}

data class ConversationDayCount(val day: String, val count: Int)

data class AssistantConversationCount(val assistantId: String, val count: Int)

data class ConversationOwner(val id: String, val assistantId: String)

data class ParentLinkRow(val id: String, val parentConversationId: String)

data class TaskBranchRow(
    val id: String,
    val parentConversationId: String,
    val assistantId: String,
    val title: String,
    val subAgentTask: String,
    val subAgentState: String,
    val updateAt: Long,
    val config: String,
)

data class SubAgentSummaryRow(
    val id: String,
    val assistantId: String,
    val title: String,
    val isPinned: Boolean,
    val isArchived: Boolean,
    val createAt: Long,
    val updateAt: Long,
    val folderId: String = "",
    val preview: String = "",
    val subAgentTask: String = "",
    val subAgentState: String = "",
)

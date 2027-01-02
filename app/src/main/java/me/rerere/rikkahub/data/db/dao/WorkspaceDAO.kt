package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity

@Dao
interface WorkspaceDAO {
    @Query("SELECT * FROM workspaces ORDER BY updated_at DESC")
    fun listFlow(): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces WHERE id = :id")
    suspend fun getById(id: String): WorkspaceEntity?

    @Query("SELECT * FROM workspaces WHERE id = :id")
    fun observeById(id: String): Flow<WorkspaceEntity?>

    @Insert
    suspend fun insert(workspace: WorkspaceEntity)

    @Query("SELECT * FROM workspaces")
    suspend fun getAll(): List<WorkspaceEntity>

    @Query("UPDATE workspaces SET name = :name, updated_at = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, name: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET name = :name, ssh_config = :config, updated_at = :updatedAt WHERE id = :id AND type = 'SSH'")
    suspend fun updateSsh(id: String, name: String, config: String, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET ssh_config = :config, updated_at = :updatedAt
        WHERE id = :id AND ssh_config = :previous
    """)
    suspend fun updateSshConfig(id: String, previous: String, config: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET storage_mounts = :mounts, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStorageMounts(id: String, mounts: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET shell_status = :shellStatus, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateShellStatus(id: String, shellStatus: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET shell_compatibility_mode = :enabled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setShellCompatibilityMode(id: String, enabled: Boolean, updatedAt: Long): Int

    /**
     * 安全开关各自一条语句: 只写自己那一列, 连点多个开关时不会把对方刚写下的值覆盖掉。
     * 每条都顺带更新 updated_at, 让后端缓存与列表排序跟着动。
     */
    @Query("UPDATE workspaces SET allow_network = :allowNetwork, updated_at = :updatedAt WHERE id = :id")
    suspend fun setAllowNetwork(id: String, allowNetwork: Boolean, updatedAt: Long): Int

    @Query("UPDATE workspaces SET path_shield_enabled = :enabled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setPathShieldEnabled(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("UPDATE workspaces SET path_mask_enabled = :enabled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setPathMaskEnabled(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("UPDATE workspaces SET command_intercept_enabled = :enabled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setCommandInterceptEnabled(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("UPDATE workspaces SET command_intercept_rules = :rules, updated_at = :updatedAt WHERE id = :id")
    suspend fun setCommandInterceptRules(id: String, rules: String, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET tool_approvals = :modes, updated_at = :updatedAt
        WHERE id = :id AND tool_approvals = :previous
    """)
    suspend fun updateToolModes(id: String, previous: String, modes: String, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET tool_runtime = :runtime, updated_at = :updatedAt
        WHERE id = :id AND tool_runtime = :previous
    """)
    suspend fun updateToolRuntime(id: String, previous: String, runtime: String, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET agent_md_enabled = :enabled,
            agent_md_allow_edit = CASE WHEN :enabled THEN agent_md_allow_edit ELSE 0 END,
            updated_at = :updatedAt WHERE id = :id
    """)
    suspend fun setAgentMdEnabled(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET agent_md_allow_edit = :allowed, updated_at = :updatedAt
        WHERE id = :id AND agent_md_enabled = 1 AND agent_md_override != ''
    """)
    suspend fun setAgentMdAllowEdit(id: String, allowed: Boolean, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET agent_md_git_ignore = :enabled, updated_at = :updatedAt WHERE id = :id
    """)
    suspend fun setAgentMdGitIgnore(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET agent_md_file = :file, updated_at = :updatedAt WHERE id = :id
    """)
    suspend fun setAgentMdFile(id: String, file: String, updatedAt: Long): Int

    // 切换自动/手填来源时，不能把之前授予的写权限转给另一份内容。
    @Query("""
        UPDATE workspaces SET agent_md_override = :text, updated_at = :updatedAt,
            agent_md_allow_edit = CASE WHEN :text = '' THEN 0 ELSE agent_md_allow_edit END
        WHERE id = :id AND agent_md_override = :previous
    """)
    suspend fun setAgentMdOverride(id: String, previous: String, text: String, updatedAt: Long): Int

    @Query("""
        UPDATE workspaces SET agent_md_override = :text, updated_at = :updatedAt
        WHERE id = :id AND agent_md_enabled = 1 AND agent_md_allow_edit = 1
            AND agent_md_override != '' AND agent_md_override = :previous
    """)
    suspend fun editAgentMdOverride(id: String, previous: String, text: String, updatedAt: Long): Int
    // 下面几个在 SandboxSessions 的锁内同步调用, 必须在 IO 线程上
    @Query("SELECT sandbox_id FROM workspaces WHERE id = :id")
    fun getSandboxId(id: String): String?

    @Query("UPDATE workspaces SET sandbox_id = :sandboxId WHERE id = :id")
    fun setSandboxId(id: String, sandboxId: String?): Int

    @Query("SELECT sandbox_config FROM workspaces WHERE id = :id")
    fun getSandboxConfig(id: String): String?

    @Query("UPDATE workspaces SET name = :name, sandbox_config = :config, updated_at = :updatedAt WHERE id = :id")
    fun updateSandbox(id: String, name: String, config: String, updatedAt: Long): Int

    @Query("DELETE FROM workspaces WHERE id = :id")
    fun deleteByIdBlocking(id: String): Int

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: String): Int
}

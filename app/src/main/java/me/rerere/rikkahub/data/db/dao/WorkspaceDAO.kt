package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity

@Dao
interface WorkspaceDAO {
    @Query("SELECT * FROM workspaces ORDER BY updated_at DESC")
    fun listFlow(): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces WHERE id = :id")
    suspend fun getById(id: String): WorkspaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workspace: WorkspaceEntity)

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

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: String): Int
}

package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.rerere.rikkahub.data.model.SandboxWorkspaceSettings
import me.rerere.rikkahub.data.model.SshWorkspaceSettings
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.WorkspaceStorageMount
import me.rerere.rikkahub.data.model.WorkspaceToolMode
import me.rerere.rikkahub.data.model.decodeToolRuntimeSettings
import me.rerere.rikkahub.data.model.decodeWorkspaceToolModes
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.workspace.Workspace
import me.rerere.workspace.WorkspaceBindMount
import me.rerere.workspace.WorkspaceCapabilities
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspacePathMask
import me.rerere.workspace.WorkspaceSecurityOptions
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceType
import me.rerere.workspace.sandbox.SandboxWorkspaceBackend
import me.rerere.workspace.ssh.SshWorkspaceBackend
import java.io.File

@Entity(
    tableName = "workspaces",
    indices = [
        Index(value = ["root"], unique = true),
        Index(value = ["updated_at"]),
    ],
)
data class WorkspaceEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("name")
    val name: String,
    @ColumnInfo("root")
    val root: String,
    @ColumnInfo("shell_status")
    val shellStatus: String = WorkspaceShellStatus.DISABLED.name,
    @ColumnInfo("created_at")
    val createdAt: Long,
    @ColumnInfo("updated_at")
    val updatedAt: Long,
    @ColumnInfo("last_access_at")
    val lastAccessAt: Long? = null,
    // 工具模式覆盖项。仍读取旧版的布尔值，未配置的工具沿用默认值。
    @ColumnInfo("tool_approvals", defaultValue = "{}")
    val toolApprovals: String = "{}",
    @ColumnInfo("shell_compatibility_mode", defaultValue = "0")
    val shellCompatibilityMode: Boolean = false,
    @ColumnInfo("type", defaultValue = "LOCAL")
    val type: String = WorkspaceType.LOCAL.name,
    // SSH 工作区的连接配置 (SshWorkspaceSettings 的 JSON, 凭据为 Keystore 密文), 本地工作区为 null
    @ColumnInfo("ssh_config")
    val sshConfig: String? = null,
    // 挂载进 Rootfs 的共享存储目录 (WorkspaceStorageMount 列表的 JSON), 只对本地工作区生效
    @ColumnInfo("storage_mounts", defaultValue = "[]")
    val storageMounts: String = "[]",
    // 工作区安全开关, 只对本地工作区生效 (SSH 工作区不显示也不应用)。
    // 默认值保持旧工作区行为: 允许联网、不屏蔽私有目录路径
    @ColumnInfo("allow_network", defaultValue = "1")
    val allowNetwork: Boolean = true,
    @ColumnInfo("path_shield_enabled", defaultValue = "0")
    val pathShieldEnabled: Boolean = false,
    // 把绑定工作区文件区的真实根路径对外显示为 ~/，本地与 SSH 工作区都适用。
    @ColumnInfo("path_mask_enabled", defaultValue = "0")
    val pathMaskEnabled: Boolean = false,
    // 命令拦截：每行一条 glob / regex 规则，在工具与命令执行入口拒绝匹配命令。
    @ColumnInfo("command_intercept_enabled", defaultValue = "0")
    val commandInterceptEnabled: Boolean = false,
    @ColumnInfo("command_intercept_rules", defaultValue = "")
    val commandInterceptRules: String = "",
    // 每个工具的运行期设置（回传 / 限流），键是工具名，值是 ToolRuntimeSetting 的 JSON。
    // 空表表示全部按默认行为走，旧工作区升级后不会改变任何工具的行为
    @ColumnInfo("tool_runtime", defaultValue = "{}")
    val toolRuntime: String = "{}",
    // 旧工作区由 47 → 48 迁移保留自动注入；新建工作区需要主动开启。
    @ColumnInfo("agent_md_enabled", defaultValue = "0")
    val agentMdEnabled: Boolean = false,
    @ColumnInfo("agent_md_file", defaultValue = "AUTO")
    val agentMdFile: String = "AUTO",
    @ColumnInfo("agent_md_allow_edit", defaultValue = "0")
    val agentMdAllowEdit: Boolean = false,
    @ColumnInfo("agent_md_git_ignore", defaultValue = "0")
    val agentMdGitIgnore: Boolean = false,
    @ColumnInfo("agent_md_override", defaultValue = "")
    val agentMdOverride: String = "",
    // 云沙箱工作区的配置 (SandboxWorkspaceSettings 的 JSON, API Key 为 Keystore 密文), 其他类型为 null
    @ColumnInfo("sandbox_config")
    val sandboxConfig: String? = null,
    // 当前使用的 sandbox, 首次使用时才创建
    @ColumnInfo("sandbox_id")
    val sandboxId: String? = null,
) {
    fun isSsh(): Boolean = type == WorkspaceType.SSH.name

    fun isSandbox(): Boolean = type == WorkspaceType.SANDBOX.name

    fun isRemote(): Boolean = !capabilities().rootfs

    // 类型字段损坏/来自更新的版本时按「什么都不能做」处理:
    // 兜底成 LOCAL 等于把 rootfs、本机文件、写文件工具一起送出去, 方向反了
    fun capabilities(): WorkspaceCapabilities =
        runCatching { WorkspaceType.valueOf(type) }.getOrNull()?.capabilities
            ?: WorkspaceCapabilities(
                rootfs = false,
                terminal = false,
                localFiles = false,
                fileWriteTools = false,
                backgroundShell = false,
            )

    fun sshSettings(): SshWorkspaceSettings? = sshConfig?.let { config ->
        runCatching { JsonInstant.decodeFromString<SshWorkspaceSettings>(config) }.getOrNull()
    }

    fun sandboxSettings(): SandboxWorkspaceSettings? = sandboxConfig?.let { config ->
        runCatching { JsonInstant.decodeFromString<SandboxWorkspaceSettings>(config) }.getOrNull()
    }

    /** 工作区文件目录在执行环境内的绝对路径, 不需要连接即可得到, 供界面展示 */
    fun workspaceDir(): String = when {
        isSsh() -> sshSettings()?.let { SshWorkspaceBackend.layoutOf(it.remoteDir).workspaceDir } ?: "/"
        isSandbox() -> sandboxSettings()?.let { SandboxWorkspaceBackend.layoutOf(it.workspaceDir).workspaceDir } ?: "/"
        else -> WorkspaceManager.ROOTFS_WORKSPACE_DIR
    }

    /** 绑定选择器与详情等面向外界的展示路径；执行仍使用 [workspaceDir]。 */
    fun displayWorkspaceDir(): String = WorkspacePathMask.displayRoot(workspaceDir(), pathMaskEnabled)

    /** 把环境内绝对路径换成路径掩盖后的展示形式。 */
    fun displayPath(path: String): String =
        WorkspacePathMask.displayPath(workspaceDir(), path, pathMaskEnabled)

    fun storageMountList(): List<WorkspaceStorageMount> = runCatching {
        JsonInstant.decodeFromString<List<WorkspaceStorageMount>>(storageMounts)
    }.getOrDefault(emptyList())

    /** 叠加在全局挂载表之后的工作区自有挂载; 共享存储目录在 Rootfs 内挂到同一路径 */
    fun extraBindMounts(): List<WorkspaceBindMount> =
        if (!capabilities().rootfs) {
            emptyList()
        } else {
            storageMountList().map { mount ->
                WorkspaceBindMount(source = File(mount.path), target = mount.path, writable = mount.writable)
            }
        }

    fun supportsTerminal(): Boolean =
        capabilities().terminal && shellStatus != WorkspaceShellStatus.DISABLED.name

    fun toolModes(): Map<String, WorkspaceToolMode> = decodeWorkspaceToolModes(toolApprovals)

    /** 每个工具的运行期设置；没配过的工具不在表里，读出来就是默认行为。 */
    fun toolRuntimeSettings(): Map<String, ToolRuntimeSetting> = decodeToolRuntimeSettings(toolRuntime)

    /**
     * 交给 workspace 模块的安全开关。
     *
     * SSH 工作区不适用这两个本地开关: 记录里虽然带着默认值, 但 SSH 后端拿不到它们,
     * 也不会通过网络限制/路径屏蔽的路径生效。
     */
    fun securityOptions(): WorkspaceSecurityOptions = WorkspaceSecurityOptions(
        allowNetwork = allowNetwork,
        pathShieldEnabled = pathShieldEnabled,
    )

    fun toWorkspace(): Workspace = Workspace(
        id = id,
        name = name,
        root = root,
        shellStatus = runCatching { WorkspaceShellStatus.valueOf(shellStatus) }
            .getOrDefault(WorkspaceShellStatus.DISABLED),
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastAccessAt = lastAccessAt,
    )
}

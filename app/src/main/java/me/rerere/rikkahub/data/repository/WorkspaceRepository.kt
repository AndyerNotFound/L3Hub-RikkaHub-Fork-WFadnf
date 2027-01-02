package me.rerere.rikkahub.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.dao.WorkspaceDAO
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.SavedSshSecrets
import me.rerere.rikkahub.data.model.QWEN_MIN_IDLE_MINUTES
import me.rerere.rikkahub.data.model.SandboxProvider
import me.rerere.rikkahub.data.model.SandboxService
import me.rerere.rikkahub.data.model.SandboxWorkspaceDraft
import me.rerere.rikkahub.data.model.SandboxWorkspaceSettings
import me.rerere.rikkahub.data.model.SshWorkspaceDraft
import me.rerere.rikkahub.data.model.SshWorkspaceSettings
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.WorkspaceStorageMount
import me.rerere.rikkahub.data.model.WorkspaceToolDefaults
import me.rerere.rikkahub.data.model.dropUndecryptableSecrets
import me.rerere.rikkahub.data.model.encodeToolRuntimeSettings
import me.rerere.rikkahub.data.model.normalizeStorageMountPath
import me.rerere.rikkahub.data.model.toolMode
import me.rerere.rikkahub.data.sync.SyncTombstones
import me.rerere.rikkahub.data.workspace.AGENT_MD_MAX_BYTES
import me.rerere.rikkahub.data.workspace.AgentMdFile
import me.rerere.rikkahub.data.workspace.AgentMdSource
import me.rerere.rikkahub.data.workspace.agentMdIgnoreSuffix
import me.rerere.rikkahub.data.workspace.fitsAgentMdLimit
import me.rerere.rikkahub.data.workspace.resolveAgentMd
import me.rerere.rikkahub.data.model.withoutWorkspace
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.SecretCipher
import me.rerere.workspace.RemoteShell
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstaller
import me.rerere.workspace.WorkspaceBackend
import me.rerere.workspace.WorkspaceBackgroundCommand
import me.rerere.workspace.WorkspaceCommandRules
import me.rerere.workspace.WorkspaceCommandResult
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceLayout
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspacePaths
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import me.rerere.workspace.WorkspaceType
import me.rerere.workspace.sandbox.SandboxConnectionConfig
import me.rerere.workspace.sandbox.SandboxDialect
import me.rerere.workspace.sandbox.SandboxSessions
import me.rerere.workspace.sandbox.SandboxStatus
import me.rerere.workspace.sandbox.SandboxWorkspaceBackend
import me.rerere.workspace.ssh.SshAuthType
import me.rerere.workspace.ssh.SshConnectionConfig
import me.rerere.workspace.ssh.SshConnectionPool
import me.rerere.workspace.ssh.SshPoolState
import me.rerere.workspace.ssh.SshProbeResult
import me.rerere.workspace.ssh.SshWorkspaceBackend
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.uuid.Uuid

class WorkspaceRepository(
    private val dao: WorkspaceDAO,
    private val manager: WorkspaceManager,
    private val rootfsInstaller: RootfsInstaller,
    private val settingsStore: SettingsStore,
    private val sshPool: SshConnectionPool,
    private val folderRepository: FolderRepository,
    private val database: AppDatabase? = null,
    private val sandboxSessions: SandboxSessions,
) {
    fun listFlow(): Flow<List<WorkspaceEntity>> = dao.listFlow()

    fun observeById(id: String): Flow<WorkspaceEntity?> = dao.observeById(id)

    /**
     * 后端句柄按工作区缓存; 工作区记录一改 (updatedAt 变) 就重建。
     *
     * 一次工具调用常常连着读、写、stat 同一个工作区, 原先每次都要重查数据库、重新解密
     * SSH 凭据、再新建一个后端对象。缓存按访问顺序淘汰, 只留最近用到的几个。
     */
    private val backendCache = object : LinkedHashMap<String, CachedBackend>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedBackend>): Boolean =
            size > MAX_CACHED_BACKENDS
    }

    private class CachedBackend(val updatedAt: Long, val backend: WorkspaceBackend)

    /** SSH 连接池的实时状态，界面上用来显示连接指示灯 */
    val sshStates: StateFlow<Map<String, SshPoolState>> get() = sshPool.states

    suspend fun checkIntegrity() = withContext(Dispatchers.IO) {
        val workspaces = dao.getAll()
        for (workspace in workspaces) {
            // 文件不在本机的工作区 (如远程) 没有本地目录和 Rootfs
            if (!workspace.capabilities().localFiles) continue
            val dir = manager.workspaceDir(workspace.root)
            if (!dir.exists()) {
                // 目录缺失时不删除记录(例如恢复备份后工作区文件未随数据库一起恢复),
                // 仅标记为 BROKEN 以保留记录与助手绑定, 避免误删用户工作区
                Log.w(TAG, "Workspace directory missing, marking as broken: id=${workspace.id}, root=${workspace.root}")
                if (workspace.shellStatus != WorkspaceShellStatus.BROKEN.name) {
                    updateShellState(workspace.id, WorkspaceShellStatus.BROKEN.name)
                }
                continue
            }
            val statusName = workspace.shellStatus
            if ((statusName == WorkspaceShellStatus.READY.name || statusName == WorkspaceShellStatus.INSTALLING.name) &&
                !manager.hasRootfs(workspace.root)
            ) {
                Log.w(TAG, "Rootfs missing, resetting shell status: id=${workspace.id}")
                updateShellState(workspace.id, WorkspaceShellStatus.DISABLED.name)
            }
        }
    }

    suspend fun getById(id: String): WorkspaceEntity? = dao.getById(id)

    suspend fun create(name: String): WorkspaceEntity {
        val id = Uuid.random().toString()
        val now = System.currentTimeMillis()
        val finalName = name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = null)) throw WorkspaceNameTakenException(finalName)
        val workspace = WorkspaceEntity(
            id = id,
            name = finalName,
            root = id,
            createdAt = now,
            updatedAt = now,
            lastAccessAt = null,
        )
        manager.ensureWorkspace(workspace.root)
        dao.insert(workspace)
        return workspace
    }

    /** 用一条临时连接测试 SSH 配置; [id] 不为空时, 表单里留空的凭据沿用该工作区已保存的值 */
    suspend fun probeSsh(id: String?, draft: SshWorkspaceDraft): SshProbeResult {
        val previous = id?.let { dao.getById(it)?.sshSettings() }
        return runInterruptible(Dispatchers.IO) {
            sshPool.probe(draft.toSettings(previous).toConnectionConfig())
        }
    }

    /**
     * 已保存的凭据在当前设备上能否解密。解不开的密文 (回到另一台设备或另一个包名的备份)
     * 会被顺手清掉, 免得每次连接都在解密这一步失败。
     */
    suspend fun usableSavedSecrets(id: String): SavedSshSecrets = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext SavedSshSecrets()
        val previous = workspace.sshConfig ?: return@withContext SavedSshSecrets()
        val settings = workspace.sshSettings() ?: return@withContext SavedSshSecrets()
        val cleaned = settings.dropUndecryptableSecrets(SecretCipher::canDecrypt)
        if (cleaned != settings) {
            dao.updateSshConfig(
                id = id,
                previous = previous,
                config = JsonInstant.encodeToString(cleaned),
                updatedAt = System.currentTimeMillis(),
            )
        }
        SavedSshSecrets(
            hasPassword = cleaned.encryptedPassword != null,
            hasPrivateKey = cleaned.encryptedPrivateKey != null,
            unusable = cleaned != settings,
        )
    }

    /** 新建 ([id] 为 null) 或更新 SSH 工作区 */
    suspend fun saveSsh(id: String?, draft: SshWorkspaceDraft): WorkspaceEntity {
        val existing = id?.let { dao.getById(it) ?: error("Workspace not found: $it") }
        require(existing == null || existing.isSsh()) { "Not an SSH workspace: $id" }
        val finalName = draft.name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val settings = withContext(Dispatchers.IO) { draft.toSettings(existing?.sshSettings()) }
        val config = JsonInstant.encodeToString(settings)
        val now = System.currentTimeMillis()
        val workspace = if (existing != null) {
            check(dao.updateSsh(existing.id, finalName, config, now) > 0) {
                "Workspace not found: ${existing.id}"
            }
            dao.getById(existing.id) ?: error("Workspace not found: ${existing.id}")
        } else {
            val newId = Uuid.random().toString()
            WorkspaceEntity(
                id = newId,
                name = finalName,
                root = newId,
                // 远程工作区不需要安装 Rootfs, 视为 shell 已就绪
                shellStatus = WorkspaceShellStatus.READY.name,
                createdAt = now,
                updatedAt = now,
                type = WorkspaceType.SSH.name,
                sshConfig = config,
            ).also { dao.insert(it) }
        }
        withContext(Dispatchers.IO) { sshPool.close(workspace.id) }
        return workspace
    }

    /** 检查地址和 API Key, 不会创建 sandbox; [id] 不为空时, 留空的 API Key 沿用已保存的值 */
    suspend fun probeSandbox(id: String?, draft: SandboxWorkspaceDraft) {
        val previous = id?.let { dao.getById(it)?.sandboxSettings() }
        runInterruptible(Dispatchers.IO) {
            sandboxSessions.verify(draft.toSettings(previous).toConnectionConfig())
        }
    }

    suspend fun saveSandbox(id: String?, draft: SandboxWorkspaceDraft): WorkspaceEntity {
        val existing = id?.let { dao.getById(it) ?: error("Workspace not found: $it") }
        require(existing == null || existing.isSandbox()) { "Not a sandbox workspace: $id" }
        val finalName = draft.name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val now = System.currentTimeMillis()
        if (existing != null) return updateSandbox(existing, finalName, draft, now)

        val settings = withContext(Dispatchers.IO) { draft.toSettings(previous = null) }
        val newId = Uuid.random().toString()
        return WorkspaceEntity(
            id = newId,
            name = finalName,
            root = newId,
            // 首次使用时才创建 sandbox, 不需要安装, 视为 shell 已就绪
            shellStatus = WorkspaceShellStatus.READY.name,
            createdAt = now,
            updatedAt = now,
            type = WorkspaceType.SANDBOX.name,
            sandboxConfig = JsonInstant.encodeToString(settings),
        ).also { dao.insert(it) }
    }

    private suspend fun updateSandbox(
        existing: WorkspaceEntity,
        name: String,
        draft: SandboxWorkspaceDraft,
        now: Long,
    ): WorkspaceEntity = runInterruptible(Dispatchers.IO) {
        val previous = existing.sandboxSettings()
        val settings = draft.toSettings(previous)
        val config = JsonInstant.encodeToString(settings)
        // 可能正在创建 sandbox, 等它结束后再判断能不能改
        sandboxSessions.exclusive(existing.id) {
            // 这些只在创建时生效, 换了服务商还会找不到原来的 sandbox, 留下没人管的
            if (dao.getSandboxId(existing.id) != null && previous != null && !settings.sameSandboxAs(previous)) {
                throw SandboxLockedException()
            }
            check(dao.updateSandbox(existing.id, name, config, now) > 0) { "Workspace not found: ${existing.id}" }
        }
        existing.copy(name = name, sandboxConfig = config, updatedAt = now)
    }

    suspend fun sandboxStatus(id: String): SandboxStatus = withSandbox(id) { sandboxSessions.status(id, it) }

    suspend fun pauseSandbox(id: String) = withSandbox(id) { sandboxSessions.pause(id, it) }

    suspend fun resetSandbox(id: String) = withSandbox(id) { sandboxSessions.kill(id, it) }

    private suspend fun <T> withSandbox(id: String, block: (SandboxConnectionConfig) -> T): T {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return runInterruptible(Dispatchers.IO) { block(workspace.sandboxConnection()) }
    }

    suspend fun rename(id: String, name: String): Boolean {
        val workspace = dao.getById(id) ?: return false
        val finalName = name.trim().ifBlank { workspace.name }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        return dao.rename(id, finalName, System.currentTimeMillis()) > 0
    }

    /** 名字是否已被其他 workspace 占用（trim 后精确匹配，排除 [excludeId] 自身） */
    suspend fun isNameTaken(name: String, excludeId: String?): Boolean {
        val target = name.trim()
        return dao.getAll().any { it.id != excludeId && it.name.trim() == target }
    }

    internal suspend fun agentMdSource(
        workspace: WorkspaceEntity,
        cwd: String?,
        preview: Boolean = false,
    ): AgentMdSource? {
        if (!preview && !workspace.agentMdEnabled) return null
        // 本地文件区不依赖 Rootfs 安装。远程未就绪时只能使用手填内容。
        if (workspace.agentMdOverride.isBlank() && !workspace.capabilities().localFiles &&
            workspace.shellStatus != WorkspaceShellStatus.READY.name
        ) return null
        return resolveAgentMd(
            workspaceDir = workspace.workspaceDir(),
            cwd = cwd,
            overrideText = workspace.agentMdOverride,
            file = AgentMdFile.from(workspace.agentMdFile),
        ) { path ->
            withBackend(workspace, interruptible = true) {
                it.readProjectFile(path, AGENT_MD_MAX_BYTES)?.toString(Charsets.UTF_8)
            }
        }
    }

    private val gitIgnoreLock = Mutex()

    /** 只使用实际读到的项目文档的父目录。并发会话串行补缺；预览和压缩不调用此方法。 */
    internal suspend fun syncAgentMdGitIgnore(workspace: WorkspaceEntity, sourcePath: String): Boolean {
        if (!workspace.agentMdGitIgnore || workspace.agentMdOverride.isNotBlank()) return false
        val dir = sourcePath.substringBeforeLast('/').ifEmpty { "/" }
        val path = WorkspacePaths.join(dir, ".gitignore") ?: return false
        return try {
            gitIgnoreLock.withLock {
                val latest = dao.getById(workspace.id) ?: return false
                if (!latest.agentMdGitIgnore || latest.agentMdOverride.isNotBlank() ||
                    latest.sshConfig != workspace.sshConfig || latest.root != workspace.root) return false
                withBackend(latest, interruptible = true) { backend ->
                    val existing = backend.readProjectFile(path, 1024 * 1024)?.toString(Charsets.UTF_8).orEmpty()
                    val suffix = agentMdIgnoreSuffix(existing)
                    if (suffix.isNotEmpty()) backend.appendGitIgnore(dir, suffix)
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to update project .gitignore: ${workspace.id}", e)
            false
        }
    }

    suspend fun setAgentMdGitIgnore(id: String, enabled: Boolean): WorkspaceEntity {
        check(dao.setAgentMdGitIgnore(id, enabled, System.currentTimeMillis()) == 1)
        return checkNotNull(dao.getById(id))
    }

    suspend fun setAgentMdEnabled(id: String, enabled: Boolean): WorkspaceEntity {
        check(dao.setAgentMdEnabled(id, enabled, System.currentTimeMillis()) == 1)
        return checkNotNull(dao.getById(id))
    }

    internal suspend fun setAgentMdFile(id: String, file: AgentMdFile): WorkspaceEntity {
        check(dao.setAgentMdFile(id, file.name, System.currentTimeMillis()) == 1)
        return checkNotNull(dao.getById(id))
    }

    suspend fun setAgentMdAllowEdit(id: String, allowed: Boolean): WorkspaceEntity {
        check(dao.setAgentMdAllowEdit(id, allowed, System.currentTimeMillis()) == 1)
        return checkNotNull(dao.getById(id))
    }

    suspend fun setAgentMdOverride(id: String, previous: String, text: String): WorkspaceEntity {
        val value = text.ifBlank { "" }
        require(value.fitsAgentMdLimit())
        check(dao.setAgentMdOverride(id, previous, value, System.currentTimeMillis()) == 1) {
            "AGENT.md changed. Reload before saving."
        }
        return checkNotNull(dao.getById(id))
    }

    /** 模型只可更新已有覆盖；原文或权限发生变化时不能覆盖用户刚保存的设置。 */
    internal suspend fun editAgentMdOverride(id: String, previous: String, text: String): Long {
        require(text.isNotBlank() && text.fitsAgentMdLimit()) { "AGENT.md must be nonblank and at most 64 KiB." }
        val now = System.currentTimeMillis()
        check(dao.editAgentMdOverride(id, previous, text, now) == 1) { "AGENT.md or its permissions changed." }
        return now
    }

    suspend fun setShellCompatibilityMode(id: String, enabled: Boolean) {
        dao.setShellCompatibilityMode(id, enabled, System.currentTimeMillis())
    }

    /**
     * 本地工作区的联网开关。SSH 工作区不显示也不应用这两个本地开关, 直接拒绝。
     *
     * 返回写库后的记录, 供界面用落库值刷新开关; 写库失败时抛异常, 界面保持旧值。
     */
    suspend fun setAllowNetwork(id: String, allowNetwork: Boolean): WorkspaceEntity {
        requireLocalWorkspace(id)
        check(dao.setAllowNetwork(id, allowNetwork, System.currentTimeMillis()) > 0) {
            "Workspace not found: $id"
        }
        // 安全开关决定后端怎么建; 同一毫秒内改两次时 updated_at 可能没变, 缓存里还是旧配置的后端
        invalidateBackend(id)
        return dao.getById(id) ?: error("Workspace not found: $id")
    }

    /** 本地工作区的私有目录路径屏蔽开关; 只写自己那一列, 与联网开关互不覆盖。 */
    suspend fun setPathShieldEnabled(id: String, enabled: Boolean): WorkspaceEntity {
        requireLocalWorkspace(id)
        check(dao.setPathShieldEnabled(id, enabled, System.currentTimeMillis()) > 0) {
            "Workspace not found: $id"
        }
        invalidateBackend(id)
        return dao.getById(id) ?: error("Workspace not found: $id")
    }

    /**
     * 路径掩盖只影响提示词与展示，不改变后端执行方式，因此本地与 SSH 工作区都可使用。
     * 单列写入，不覆盖其他安全开关。
     */
    suspend fun setPathMaskEnabled(id: String, enabled: Boolean): WorkspaceEntity {
        check(dao.setPathMaskEnabled(id, enabled, System.currentTimeMillis()) > 0) {
            "Workspace not found: $id"
        }
        return dao.getById(id) ?: error("Workspace not found: $id")
    }

    /**
     * 命令拦截开关；启用前必须至少有一条可解析的规则。
     * 规则在 repository 层每次执行时读库检查，backend 不携带它，所以不用重建 backend。
     */
    suspend fun setCommandInterceptEnabled(id: String, enabled: Boolean): WorkspaceEntity {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        if (enabled) {
            require(WorkspaceCommandRules.validate(workspace.commandInterceptRules) > 0) {
                "Add at least one valid command rule before enabling interception"
            }
        }
        check(dao.setCommandInterceptEnabled(id, enabled, System.currentTimeMillis()) > 0) {
            "Workspace not found: $id"
        }
        return dao.getById(id) ?: error("Workspace not found: $id")
    }

    /** 保存多行命令规则；语法错误时抛异常，旧规则保持不变。 */
    suspend fun setCommandInterceptRules(id: String, rules: String): WorkspaceEntity {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        val ruleCount = WorkspaceCommandRules.validate(rules)
        require(!workspace.commandInterceptEnabled || ruleCount > 0) {
            "Add at least one valid rule or turn off command interception first"
        }
        check(dao.setCommandInterceptRules(id, rules, System.currentTimeMillis()) > 0) {
            "Workspace not found: $id"
        }
        return dao.getById(id) ?: error("Workspace not found: $id")
    }

    private suspend fun requireLocalWorkspace(id: String) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        require(!workspace.isRemote()) {
            "Workspace security switches are only available for local workspaces"
        }
    }

    /**
     * 保存共享存储挂载列表, 路径规范化后按路径去重; 只对下次执行的命令和新开的终端生效。
     * 新加入的路径必须是可访问的目录, 已保存的路径不再校验, 这样 SD 卡拔出后仍能删除或修改其他条目。
     */
    suspend fun setStorageMounts(id: String, mounts: List<WorkspaceStorageMount>) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().rootfs) { "Storage mounts are only available for local workspaces" }
        val savedPaths = workspace.storageMountList().mapTo(HashSet()) { it.path }
        val normalized = mounts
            .map { it.copy(path = normalizeStorageMountPath(it.path)) }
            .distinctBy { it.path }
        withContext(Dispatchers.IO) {
            normalized.filterNot { it.path in savedPaths }.forEach { mount ->
                require(File(mount.path).isDirectory) {
                    "Folder does not exist, or all files access is not granted: ${mount.path}"
                }
            }
        }
        dao.updateStorageMounts(
            id = id,
            mounts = JsonInstant.encodeToString(normalized),
            updatedAt = System.currentTimeMillis(),
        )
    }

    suspend fun cycleToolMode(id: String, toolName: String): WorkspaceEntity? {
        require(toolName in WorkspaceToolDefaults) { "Unknown workspace tool: $toolName" }
        // 连点时按最新的模式循环，不覆盖工作区的其他字段。
        while (true) {
            val workspace = dao.getById(id) ?: return null
            val current = workspace.toolModes()
            val modes = current + (toolName to current.toolMode(toolName).next())
            val updated = dao.updateToolModes(
                id = id,
                previous = workspace.toolApprovals,
                modes = JsonInstant.encodeToString(modes),
                updatedAt = System.currentTimeMillis(),
            )
            if (updated > 0) return dao.getById(id)
        }
    }

    /**
     * 保存单个工具的运行期设置。
     *
     * 按「读最新 → 写自己这一条」比较并交换，连点滑杆或同时改两个工具都不会互相覆盖；
     * 默认值的条目直接删掉，读回来就是默认行为。
     */
    suspend fun setToolRuntimeSetting(
        id: String,
        toolName: String,
        setting: ToolRuntimeSetting,
    ): WorkspaceEntity? {
        require(toolName in WorkspaceToolDefaults) { "Unknown workspace tool: $toolName" }
        while (true) {
            val workspace = dao.getById(id) ?: return null
            val current = workspace.toolRuntimeSettings()
            val next = current + (toolName to setting.normalized())
            val updated = dao.updateToolRuntime(
                id = id,
                previous = workspace.toolRuntime,
                runtime = encodeToolRuntimeSettings(next),
                updatedAt = System.currentTimeMillis(),
            )
            if (updated > 0) return dao.getById(id)
        }
    }

    suspend fun installRootfs(
        id: String,
        url: String,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Boolean {
        val workspace = dao.getById(id) ?: return false
        require(workspace.capabilities().rootfs) { "Rootfs is not available for ${workspace.type} workspaces" }
        updateShellState(workspace, WorkspaceShellStatus.INSTALLING.name)
        try {
            // runInterruptible 让协程取消转成线程中断, 打断 install 内阻塞的下载/解压循环
            runInterruptible(Dispatchers.IO) {
                rootfsInstaller.install(workspace.root, url, onProgress)
            }
            updateShellState(workspace, WorkspaceShellStatus.READY.name)
            return true
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw e
        } catch (e: InterruptedException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw CancellationException("Rootfs install cancelled").also { it.initCause(e) }
        } catch (e: Throwable) {
            Log.e(TAG, "installRootfs failed: workspace=${workspace.id}, root=${workspace.root}, url=$url", e)
            updateShellState(workspace, WorkspaceShellStatus.BROKEN.name)
            throw e
        }
    }

    /** 工作区在执行环境内的目录约定, 工作区不存在时返回 null */
    suspend fun layout(id: String): WorkspaceLayout? = dao.getById(id)?.let { layout(it) }

    /** Derive the layout from an already loaded record without building the backend. */
    internal fun layout(workspace: WorkspaceEntity): WorkspaceLayout? =
        // 只需要目录约定, 不解密凭据也不建立连接
        when {
            workspace.isSsh() -> workspace.sshSettings()?.let { SshWorkspaceBackend.layoutOf(it.remoteDir) }

            workspace.isSandbox() ->
                workspace.sandboxSettings()?.let { SandboxWorkspaceBackend.layoutOf(it.workspaceDir) }

            else -> manager.layout(workspace.extraBindMounts())
        }

    suspend fun listFiles(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): List<WorkspaceFileEntry> {
        val workspace = dao.getById(id) ?: return emptyList()
        return runInterruptible(Dispatchers.IO) { backendOf(workspace).listFiles(area, path) }
    }

    suspend fun readText(
        id: String,
        path: String,
    ): String = readFromBackend(id) { it.readText(path) }

    suspend fun writeText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry = withBackend(id) { it.writeText(path, text, overwrite) }

    /**
     * 读取文本用于应用内预览/编辑, 支持两个存储区.
     * FILES 区走 [WorkspaceBackend.readText] (自带大小保护); LINUX 区通过 exportFile 读入内存,
     * 因此这里对 LINUX 区显式做大小限制, 避免大文件撑爆内存.
     */
    suspend fun readTextForPreview(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): String = readFromBackend(id) { backend ->
        when (area) {
            WorkspaceStorageArea.FILES -> backend.readText(path)
            WorkspaceStorageArea.LINUX -> {
                val size = backend.fileSize(area, path)
                require(size <= MAX_PREVIEW_BYTES) {
                    "文件过大, 无法预览 ($size bytes)"
                }
                ByteArrayOutputStream().use { out ->
                    backend.exportFile(area, path, out)
                    out.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    suspend fun importFile(
        id: String,
        area: WorkspaceStorageArea,
        destinationPath: String,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry = withBackend(id) { it.importFile(area, destinationPath, fileName, inputStream) }

    suspend fun createDirectory(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): WorkspaceFileEntry = withBackend(id) { it.createDirectory(area, path) }

    /** 宿主机上可直接访问的文件; 没有本地落点的工作区返回 null */
    suspend fun resolveFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): File? = withBackend(id) { it.localFile(area, path) }

    suspend fun exportFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        outputStream: OutputStream,
    ) = readFromBackend(id) { it.exportFile(area, path, outputStream) }

    /** 按环境内绝对路径读取文件大小, 本地工作区支持 /workspace、bind mount 与 Rootfs 内部路径 */
    suspend fun absoluteFileSize(
        id: String,
        path: String,
    ): Long = readFromBackend(id) { it.absoluteFileSize(path) }

    /** 按环境内绝对路径解析宿主机上的文件, 不存在、不是文件或没有本地落点时返回 null */
    suspend fun resolveAbsoluteFile(
        id: String,
        path: String,
    ): File? = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext null
        runCatching { backendOf(workspace).localAbsoluteFile(path) }
            .getOrNull()
            ?.takeIf { it.isFile }
    }

    internal suspend fun shell(workspace: WorkspaceEntity): String =
        withBackend(workspace, interruptible = true) { it.shell() }

    internal suspend fun readAbsoluteFile(id: String, path: String, maxBytes: Int): ByteArray =
        readFromBackend(id) { it.readAbsoluteFile(path, maxBytes) }

    internal suspend fun readAbsoluteFile(workspace: WorkspaceEntity, path: String, maxBytes: Int): ByteArray =
        withBackend(workspace, interruptible = true) { it.readAbsoluteFile(path, maxBytes) }

    /** 按环境内绝对路径写入文本; 本地工作区在 Rootfs 内执行 shell 写入, 因此和命令一样支持取消 */
    suspend fun writeAbsoluteText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry = withBackend(id, interruptible = true) {
        it.writeAbsoluteText(path, text, overwrite)
    }

    /** 按环境内绝对路径导出文件内容, 本地工作区支持 /workspace、bind mount 与 Rootfs 内部路径 */
    suspend fun exportAbsoluteFile(
        id: String,
        path: String,
        outputStream: OutputStream,
    ) = readFromBackend(id) { it.exportAbsoluteFile(path, outputStream) }

    suspend fun deleteFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        recursive: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext false
        backendOf(workspace).deleteFile(area, path, recursive)
    }

    /**
     * 执行命令。命令拦截规则在所有用户/模型命令的统一入口检查：每次读库取最新开关和规则，
     * 命中就在执行前抛出 `WorkspaceCommandBlockedException`。
     *
     * [commandForRules] 是用来匹配规则的文本，默认就是 [command] 本身。后台命令的 wrapper
     * 要传原始命令，否则 wrapper 里的 mkdir / nohup 会被用户规则误拦。
     */
    suspend fun executeCommand(
        id: String,
        command: String,
        cwd: String = "",
        timeoutMillis: Long = WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS,
        stdin: ByteArray? = null,
        commandForRules: String = command,
    ): WorkspaceCommandResult {
        // 所有用户/模型命令的统一入口：每次读库取最新开关和规则，命中就在执行前拦下。
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        requireCommandAllowed(workspace, commandForRules)
        // runInterruptible 让协程取消转化为线程中断，从而打断阻塞的 Process.waitFor 并杀掉进程
        return withBackend(workspace, interruptible = true) {
            it.executeCommand(command, cwd, timeoutMillis, stdin)
        }
    }

    /** 在后台启动命令并立即返回, 进程的生命周期由调用方管理；同样先过命令拦截规则。 */
    suspend fun startBackgroundCommand(
        id: String,
        command: String,
        cwd: String,
        taskId: String,
    ): WorkspaceBackgroundCommand {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        requireCommandAllowed(workspace, command)
        return withBackend(workspace, interruptible = false) { it.startBackgroundCommand(command, cwd, taskId) }
    }

    private fun requireCommandAllowed(workspace: WorkspaceEntity, command: String) {
        WorkspaceCommandRules.requireAllowed(
            command = command,
            enabled = workspace.commandInterceptEnabled,
            rulesText = workspace.commandInterceptRules,
        )
    }

    /**
     * 云沙箱工作区先终止 sandbox 再删除, 失败时抛出异常并保留工作区, 否则 sandbox 会留在用户账号里没人管;
     * [force] 为 true 时跳过终止。
     */
    suspend fun delete(id: String, force: Boolean = false): Boolean {
        val workspace = dao.getById(id) ?: return false
        if (workspace.isSandbox()) {
            runInterruptible(Dispatchers.IO) {
                sandboxSessions.delete(
                    workspaceId = id,
                    config = { if (force) null else workspace.sandboxConnection() },
                    remove = { dao.deleteByIdBlocking(id) },
                )
            }
        } else {
            dao.deleteById(id)
        }
        database?.let { db ->
            withContext(Dispatchers.IO) {
                SyncTombstones.mark(db.openHelper.writableDatabase, SyncTombstones.KIND_WORKSPACE, id)
            }
        }
        withContext(Dispatchers.IO) {
            sshPool.close(id)
            invalidateBackend(id)
            if (workspace.capabilities().localFiles) manager.deleteWorkspace(workspace.root)
        }
        cleanupAssistantReferences(id)
        // 文件夹上的绑定也要摘掉，不然分组会指着一个已经不存在的工作区。
        // 这里已经删过一遍了，失败只记一笔：分组里留个失效 id 比让删除操作报错要好
        runCatching { Uuid.parse(id) }.getOrNull()?.let { workspaceId ->
            runCatching { folderRepository.detachWorkspace(workspaceId) }
                .onFailure { Log.w(TAG, "detach folder workspace failed: $workspaceId", it) }
        }
        return true
    }

    private suspend fun cleanupAssistantReferences(workspaceId: String) {
        val id = Uuid.parse(workspaceId)
        settingsStore.update { settings ->
            settings.copy(assistants = settings.assistants.map { it.withoutWorkspace(id) })
        }
    }

    /** 打开远程工作区的交互式 shell, 阻塞到连接和 shell 都建立好, 不能在主线程调用 */
    fun openRemoteShell(workspace: WorkspaceEntity, columns: Int, rows: Int): RemoteShell =
        when (val backend = backendOf(workspace)) {
            is SshWorkspaceBackend -> backend.openShell(columns, rows)
            is SandboxWorkspaceBackend -> backend.openShell(columns, rows)
            else -> error("Not a remote workspace: ${workspace.id}")
        }

    private fun backendOf(workspace: WorkspaceEntity): WorkspaceBackend {
        synchronized(backendCache) {
            backendCache[workspace.id]?.takeIf { it.updatedAt == workspace.updatedAt }
                ?.let { return it.backend }
        }
        val backend = createBackend(workspace)
        synchronized(backendCache) {
            backendCache[workspace.id] = CachedBackend(workspace.updatedAt, backend)
        }
        return backend
    }

    /** 丢掉某个工作区缓存的后端, 下一条命令/工具调用会按最新记录重建 */
    private fun invalidateBackend(id: String) {
        synchronized(backendCache) { backendCache.remove(id) }
    }

    private fun createBackend(workspace: WorkspaceEntity): WorkspaceBackend =
        if (workspace.isSsh()) {
            val settings = workspace.sshSettings() ?: error("SSH workspace config is missing: ${workspace.id}")
            SshWorkspaceBackend(sshPool, workspace.id, settings.toConnectionConfig())
        } else if (workspace.isSandbox()) {
            SandboxWorkspaceBackend(sandboxSessions, workspace.id, workspace.sandboxConnection())
        } else {
            manager.backend(
                root = workspace.root,
                shellCompatibilityMode = workspace.shellCompatibilityMode,
                extraMounts = workspace.extraBindMounts(),
                security = workspace.securityOptions(),
            )
        }

    private fun WorkspaceEntity.sandboxConnection(): SandboxConnectionConfig =
        (sandboxSettings() ?: error("Sandbox workspace config is missing: $id")).toConnectionConfig()
            .copy(revision = sandboxConfig.orEmpty())

    private fun SandboxWorkspaceSettings.toConnectionConfig(): SandboxConnectionConfig = when (provider) {
        SandboxProvider.E2B -> SandboxConnectionConfig(
            apiUrl = apiUrl,
            domain = domain,
            apiKey = encryptedApiKey?.let(::decryptSecret) ?: throw SandboxApiKeyMissingException(),
            template = template,
            workspaceDir = workspaceDir,
            idleTimeoutSeconds = idleMinutes * 60,
            autoPause = autoPause,
            publicAccess = publicAccess,
            dialect = if (service == SandboxService.QWEN) SandboxDialect.QWEN else SandboxDialect.E2B,
        )
    }

    private fun SandboxWorkspaceSettings.sameSandboxAs(other: SandboxWorkspaceSettings): Boolean =
        provider == other.provider && apiUrl == other.apiUrl && domain == other.domain &&
            template == other.template && autoPause == other.autoPause &&
            publicAccess == other.publicAccess

    private fun SandboxWorkspaceDraft.toSettings(previous: SandboxWorkspaceSettings?): SandboxWorkspaceSettings {
        val workspaceDir = workspaceDir.trim().trimEnd('/').ifEmpty { "/" }
        require(workspaceDir.startsWith("/")) { "Working directory must be an absolute path" }
        val isQwen = service == SandboxService.QWEN
        require(apiUrl.isNotBlank() && (isQwen || domain.isNotBlank())) { "API URL and domain are required" }
        require(template.isNotBlank()) { "Template is required" }
        require(idleMinutes >= if (isQwen) QWEN_MIN_IDLE_MINUTES else 1) { "Invalid idle time: $idleMinutes" }
        val apiUrl = apiUrl.trim().trimEnd('/')
        return SandboxWorkspaceSettings(
            service = service,
            apiUrl = apiUrl,
            domain = domain.trim(),
            template = template.trim(),
            workspaceDir = workspaceDir,
            idleMinutes = idleMinutes,
            autoPause = autoPause,
            publicAccess = publicAccess,
            encryptedApiKey = apiKey.trim().takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt)
                // 换了地址就不沿用, 避免把原来的 API Key 发给别的服务
                ?: previous?.takeIf { it.apiUrl == apiUrl }?.encryptedApiKey,
        )
    }

    private fun SshWorkspaceSettings.toConnectionConfig() = SshConnectionConfig(
        host = host,
        port = port,
        username = username,
        authType = authType,
        password = encryptedPassword?.let(::decryptSecret),
        privateKey = encryptedPrivateKey?.let(::decryptSecret),
        passphrase = encryptedPassphrase?.let(::decryptSecret),
        remoteDir = remoteDir,
        hostKey = hostKey,
    )

    /**
     * 表单转成持久化配置并加密凭据。编辑时留空的凭据沿用 [previous] 的密文;
     * 私钥口令跟随私钥: 换了新私钥就以表单为准, 沿用旧私钥时口令留空也沿用。
     */
    private fun SshWorkspaceDraft.toSettings(previous: SshWorkspaceSettings?): SshWorkspaceSettings {
        val remoteDir = remoteDir.trim().trimEnd('/').ifEmpty { "/" }
        require(remoteDir.startsWith("/")) { "Remote directory must be an absolute path" }
        require(host.isNotBlank()) { "Host is required" }
        require(username.isNotBlank()) { "Username is required" }
        require(port in 1..65535) { "Invalid port: $port" }
        val keepPrivateKey = privateKey.isBlank()
        // 解不开的旧密文不能沿用, 否则保存后连接仍然报同样的错
        val usable = previous?.dropUndecryptableSecrets(SecretCipher::canDecrypt)
        return SshWorkspaceSettings(
            host = host.trim(),
            port = port,
            username = username.trim(),
            authType = authType,
            remoteDir = remoteDir,
            hostKey = hostKey,
            encryptedPassword = if (authType == SshAuthType.PASSWORD) {
                password.takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt) ?: usable?.encryptedPassword
            } else {
                null
            },
            encryptedPrivateKey = if (authType == SshAuthType.PRIVATE_KEY) {
                privateKey.takeIf { it.isNotBlank() }?.let { SecretCipher.encrypt(it.trim()) }
                    ?: usable?.encryptedPrivateKey
            } else {
                null
            },
            encryptedPassphrase = when {
                authType != SshAuthType.PRIVATE_KEY -> null
                passphrase.isNotEmpty() -> SecretCipher.encrypt(passphrase)
                keepPrivateKey -> usable?.encryptedPassphrase
                else -> null
            },
        )
    }

    private fun decryptSecret(value: String): String = try {
        SecretCipher.decrypt(value)
    } catch (e: Exception) {
        throw WorkspaceCredentialsException(e)
    }

    /**
     * 取一次工作区记录与后端句柄, 再执行 [block]。
     *
     * [interruptible] 为真时取消会中断线程, 远程读取卡在网络上也能及时返回, 中途放弃没有副作用;
     * 普通写入不设中断, 免得留下写了一半的文件; 本地 Rootfs 内的写走 shell, 按写操作单独声明为可中断。
     */
    private suspend fun <T> withBackend(
        id: String,
        interruptible: Boolean = false,
        block: (WorkspaceBackend) -> T,
    ): T {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return withBackend(workspace, interruptible, block)
    }

    private suspend fun <T> withBackend(
        workspace: WorkspaceEntity,
        interruptible: Boolean,
        block: (WorkspaceBackend) -> T,
    ): T = if (interruptible) {
        try {
            runInterruptible(Dispatchers.IO) { block(backendOf(workspace)) }
        } catch (e: Exception) {
            // 被中断的读取会抛出 JSch 包装过的 IO 异常, 已取消时统一按取消处理, 免得被当成连接失败
            currentCoroutineContext().ensureActive()
            throw e
        }
    } else {
        withContext(Dispatchers.IO) { block(backendOf(workspace)) }
    }

    private suspend fun <T> readFromBackend(id: String, block: (WorkspaceBackend) -> T): T =
        withBackend(id, interruptible = true, block = block)

    private suspend fun restoreShellState(workspace: WorkspaceEntity) {
        updateShellState(workspace.id, workspace.shellStatus)
    }

    private suspend fun updateShellState(
        workspace: WorkspaceEntity,
        shellStatus: String,
    ) = updateShellState(workspace.id, shellStatus)

    private suspend fun updateShellState(
        workspaceId: String,
        shellStatus: String,
    ) {
        dao.updateShellStatus(
            id = workspaceId,
            shellStatus = shellStatus,
            updatedAt = System.currentTimeMillis(),
        )
    }

    companion object {
        private const val TAG = "WorkspaceRepository"

        /** 缓存的工作区后端个数; 手机上同时用到的通常只有一两个 */
        private const val MAX_CACHED_BACKENDS = 4
        private const val MAX_PREVIEW_BYTES = 512L * 1024
    }
}

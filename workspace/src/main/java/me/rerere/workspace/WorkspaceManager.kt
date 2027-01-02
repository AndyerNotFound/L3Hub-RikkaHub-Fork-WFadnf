package me.rerere.workspace

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption

class WorkspaceManager(
    private val baseDir: File,
    private val config: WorkspaceConfig = WorkspaceConfig(),
    private val shellRunner: WorkspaceShellRunner = HostShellRunner(),
    private val bindMounts: List<WorkspaceBindMount> = emptyList(),
    /**
     * 应用私有目录。路径屏蔽用它判断「这条路径是不是应用自己的数据」;
     * 为 null 时屏蔽只作用于挂载表, 不做按路径的落点检查。
     */
    private val appDataDir: File? = null,
) {
    private val fileSystem = WorkspaceFileSystem(config)

    init {
        baseDir.mkdirs()
    }

    /**
     * 工作区的目录约定。
     *
     * [extraMounts] 是单个工作区自己的挂载 (如用户配置的外部存储目录), 叠加在全局挂载表之后;
     * 下面凡是带这个参数的方法, 调用方需传入同一份列表, 否则 PRoot 内外看到的路径会对不上。
     */
    fun layout(extraMounts: List<WorkspaceBindMount> = emptyList()): WorkspaceLayout {
        val (writable, approval) = mountsOf(extraMounts).partition { it.writable }
        return WorkspaceLayout(
            workspaceDir = ROOTFS_WORKSPACE_DIR,
            writableRoots = listOf(ROOTFS_WORKSPACE_DIR, "/tmp") + writable.map { it.target.trimEnd('/') },
            approvalRoots = approval.map { it.target.trimEnd('/') },
        )
    }

    fun backend(
        root: String,
        shellCompatibilityMode: Boolean = false,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): WorkspaceBackend = LocalWorkspaceBackend(this, root, shellCompatibilityMode, extraMounts, security)

    private fun mountsOf(extraMounts: List<WorkspaceBindMount>): List<WorkspaceBindMount> =
        if (extraMounts.isEmpty()) bindMounts else bindMounts + extraMounts

    /**
     * PRoot 会跳过不存在的源目录, 这时 Rootfs 里对应路径落回 Rootfs 自身:
     * 写入能「成功」, 文件却不在挂载源里, 文件工具也读不到。工作区挂载失效时直接报错。
     */
    private fun requireMountsAvailable(extraMounts: List<WorkspaceBindMount>) {
        val unavailable = extraMounts.filterNot { it.source.isDirectory }
        if (unavailable.isNotEmpty()) {
            throw WorkspaceMountUnavailableException(unavailable.map { it.target })
        }
    }

    fun ensureWorkspace(root: String): File {
        val dir = workspaceDir(root)
        filesDir(root).mkdirs()
        linuxDir(root).mkdirs()
        tempDir(root).mkdirs()
        return dir
    }

    fun workspaceDir(root: String): File {
        requireValidRoot(root)
        return File(baseDir, root)
    }

    fun filesDir(root: String): File = File(workspaceDir(root), FILES_DIR)

    fun linuxDir(root: String): File = File(workspaceDir(root), LINUX_DIR)

    fun tempDir(root: String): File = File(workspaceDir(root), TEMP_DIR)

    fun hasRootfs(root: String): Boolean = isUsableRootfs(linuxDir(root))

    fun rootfsShell(root: String): String = rootfsShell(linuxDir(root))

    fun deleteWorkspace(root: String): Boolean = workspaceDir(root).deleteRecursivelyNoFollow()

    /**
     * 路径屏蔽下仍允许按绝对路径访问的私有目录落点: 这个工作区自己的目录 (文件区与
     * Rootfs 内部), 以及标了 [WorkspaceBindMount.allowFromAppData] 的共享挂载。
     *
     * 其余私有目录 —— 数据库、设置、别的会话、别的工作区 —— 一律拒绝。放行整个工作区
     * 目录是必要的: 读 `/etc/os-release` 这类 Rootfs 内部文件本来就要落到宿主目录上。
     */
    fun appDataAllowedRoots(root: String, extraMounts: List<WorkspaceBindMount>): List<File> =
        listOf(workspaceDir(root)) + mountsOf(extraMounts).filter { it.allowFromAppData }.map { it.source }

    /** 按绝对路径读写宿主机文件前的路径屏蔽检查; 开关关掉时什么都不做 */
    fun requireOutsideAppData(
        root: String,
        path: String,
        file: File,
        extraMounts: List<WorkspaceBindMount>,
        security: WorkspaceSecurityOptions,
    ) {
        if (!security.pathShieldEnabled) return
        val appData = appDataDir ?: return
        WorkspacePathShield.requireOutsideAppData(
            appDataDir = appData,
            file = file,
            allowedRoots = appDataAllowedRoots(root, extraMounts),
            path = path,
        )
    }

    fun listFiles(
        root: String,
        path: String = "",
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    ): List<WorkspaceFileEntry> =
        fileSystem.list(areaDir(root, area), path)

    fun readText(
        root: String,
        path: String,
        charset: Charset = StandardCharsets.UTF_8,
    ): String = fileSystem.readText(filesDir(root), path, charset)

    fun writeText(
        root: String,
        path: String,
        text: String,
        overwrite: Boolean = true,
        charset: Charset = StandardCharsets.UTF_8,
    ): WorkspaceFileEntry = fileSystem.writeText(filesDir(root), path, text, overwrite, charset)

    fun importFile(
        root: String,
        destinationPath: String,
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry {
        val areaRoot = areaDir(root, area)
        val targetPath = if (destinationPath.isBlank()) fileName else "$destinationPath/$fileName"
        return fileSystem.importBytes(areaRoot, targetPath, inputStream)
    }

    fun createDirectory(
        root: String,
        path: String,
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    ): WorkspaceFileEntry = fileSystem.createDirectory(areaDir(root, area), path)

    fun fileSize(
        root: String,
        path: String,
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    ): Long = resolveFile(root, path, area).length()

    fun resolveFile(
        root: String,
        path: String,
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    ): File = fileSystem.resolve(areaDir(root, area), path).also { it.requireReadableFile(path) }

    fun exportFile(
        root: String,
        path: String,
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
        outputStream: OutputStream,
    ) {
        val file = resolveFile(root, path, area)
        outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /**
     * 把 Rootfs 内的绝对路径映射到宿主机上的真实文件。
     *
     * bind mount 的 source 本身就是 Android 侧的普通目录, 因此 /skills 这类挂载路径
     * 可以直接用文件 IO 访问, 无需经过 PRoot; 只是 Rootfs 目录里对应位置是个空挂载点,
     * 按 [WorkspaceStorageArea.LINUX] 解析必然落空。
     */
    fun resolveRootfsPath(
        root: String,
        path: String,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
    ): RootfsLocation {
        val trimmed = path.trim().trimEnd('/').ifBlank { "/" }
        require(trimmed.startsWith("/")) { "Rootfs path must be absolute: $path" }

        // 按 target 长度降序, 保证 /a/b 优先于 /a 匹配
        mountsOf(extraMounts).sortedByDescending { it.target.trimEnd('/').length }.forEach { mount ->
            val target = mount.target.trimEnd('/')
            if (trimmed == target) return RootfsLocation(mount.source, "")
            if (trimmed.startsWith("$target/")) {
                return RootfsLocation(mount.source, trimmed.removePrefix("$target/"))
            }
        }

        if (trimmed == ROOTFS_WORKSPACE_DIR || trimmed.startsWith("$ROOTFS_WORKSPACE_DIR/")) {
            return RootfsLocation(
                rootDir = filesDir(root),
                relativePath = trimmed.removePrefix(ROOTFS_WORKSPACE_DIR).trimStart('/'),
            )
        }

        // 内核伪文件系统: 显式拒绝, 而不是回落到一个必然读不到的物理路径
        KERNEL_FS_MOUNTS.firstOrNull { trimmed == it || trimmed.startsWith("$it/") }?.let {
            error("$it is a kernel filesystem and cannot be read as a file, use workspace_shell instead")
        }

        return RootfsLocation(linuxDir(root), trimmed.trimStart('/'))
    }

    fun rootfsFileSize(
        root: String,
        path: String,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): Long = requireReadableRootfsFile(root, path, extraMounts, security).length()

    internal fun requireReadableRootfsFile(
        root: String,
        path: String,
        extraMounts: List<WorkspaceBindMount>,
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): File = resolveRootfsFile(root, path, extraMounts)
        .also { file ->
            requireOutsideAppData(root, path, file, extraMounts, security)
            file.requireReadableFile(path)
        }

    fun exportRootfsFile(
        root: String,
        path: String,
        outputStream: OutputStream,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ) {
        val file = requireReadableRootfsFile(root, path, extraMounts, security)
        outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /** Rootfs 内绝对路径对应的宿主机文件, 不检查是否存在 */
    fun resolveRootfsFile(root: String, path: String, extraMounts: List<WorkspaceBindMount> = emptyList()): File {
        val location = resolveRootfsPath(root, path, extraMounts)
        return fileSystem.resolve(location.rootDir, location.relativePath)
    }

    private fun File.requireReadableFile(path: String) {
        require(exists()) { "File does not exist: $path" }
        require(isFile) { "Path is not a file: $path" }
    }

    fun deleteFile(
        root: String,
        path: String,
        recursive: Boolean = false,
        area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    ): Boolean =
        fileSystem.delete(areaDir(root, area), path, recursive)

    fun moveFile(root: String, source: String, target: String, overwrite: Boolean = false): WorkspaceFileEntry =
        fileSystem.move(filesDir(root), source, target, overwrite)

    fun glob(root: String, pattern: String, path: String = ""): List<WorkspaceFileEntry> =
        fileSystem.glob(filesDir(root), pattern, path)

    fun grep(
        root: String,
        query: String,
        path: String = "",
        regex: Boolean = false,
        ignoreCase: Boolean = true,
        includeGlob: String? = null,
    ): List<WorkspaceSearchMatch> =
        fileSystem.grep(filesDir(root), query, path, regex, ignoreCase, includeGlob)

    fun executeCommand(
        root: String,
        command: String,
        cwd: String = "",
        timeoutMillis: Long = DEFAULT_COMMAND_TIMEOUT_MS,
        stdin: ByteArray? = null,
        shellCompatibilityMode: Boolean = false,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): WorkspaceCommandResult = shellRunner.execute(
        shellContext(root, command, cwd, timeoutMillis, stdin, shellCompatibilityMode, extraMounts, security)
    )

    fun startBackgroundCommand(
        root: String,
        command: String,
        cwd: String,
        id: String,
        shellCompatibilityMode: Boolean = false,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): WorkspaceBackgroundCommand = shellRunner.startBackground(
        shellContext(root, command, cwd, 0, null, shellCompatibilityMode, extraMounts, security),
        id,
    )

    private fun shellContext(
        root: String,
        command: String,
        cwd: String,
        timeoutMillis: Long,
        stdin: ByteArray?,
        shellCompatibilityMode: Boolean,
        extraMounts: List<WorkspaceBindMount>,
        security: WorkspaceSecurityOptions,
    ): WorkspaceShellContext {
        require(command.isNotBlank()) { "Command is required" }
        requireMountsAvailable(extraMounts)
        // 关掉联网但后端做不到时直接拒绝, 避免换个 shell 实现就静默放行
        require(security.allowNetwork || shellRunner.supportsNetworkIsolation) {
            "Network isolation is not supported by this shell"
        }
        val workingDir = fileSystem.resolve(filesDir(root), cwd)
        require(workingDir.exists()) { "Working directory does not exist: $cwd" }
        require(workingDir.isDirectory) { "Working path is not a directory: $cwd" }

        return WorkspaceShellContext(
            root = root,
            command = command,
            cwd = cwd,
            filesDir = filesDir(root),
            linuxDir = linuxDir(root),
            tempDir = tempDir(root),
            workingDir = workingDir,
            timeoutMillis = timeoutMillis,
            stdin = stdin,
            bindMounts = mountsOf(extraMounts),
            shellCompatibilityMode = shellCompatibilityMode,
            security = security,
        )
    }

    /** 交互式终端启动前的准备: 补齐目录, 并按当前网络刷新 Rootfs 的 DNS 等配置 */
    fun prepareTerminal(
        root: String,
        nameservers: List<String>,
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ) {
        ensureWorkspace(root)
        bindMounts.forEach { it.source.mkdirs() }
        // 关掉联网时不把公网 DNS 写进 Rootfs: 过滤器已经拦掉 socket(), 留着只会误导
        val servers = if (security.allowNetwork) nameservers else listOf("127.0.0.1")
        RootfsPatcher().patch(
            linuxDir(root),
            RootfsPatchOptions(nameservers = servers, replaceDns = !security.allowNetwork),
        )
    }

    fun terminalLaunch(
        root: String,
        shellCompatibilityMode: Boolean,
        extraMounts: List<WorkspaceBindMount> = emptyList(),
        security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
    ): WorkspaceTerminalLaunch? {
        requireMountsAvailable(extraMounts)
        require(security.allowNetwork || shellRunner.supportsNetworkIsolation) {
            "Network isolation is not supported by this shell"
        }
        return shellRunner.terminalLaunch(
            WorkspaceTerminalContext(
                filesDir = filesDir(root),
                linuxDir = linuxDir(root),
                tempDir = tempDir(root),
                bindMounts = mountsOf(extraMounts),
                shellCompatibilityMode = shellCompatibilityMode,
                security = security,
            )
        )
    }

    private fun requireValidRoot(root: String) {
        require(root.matches(ROOT_NAME_REGEX)) {
            "Invalid workspace root name: $root"
        }
    }

    private fun areaDir(root: String, area: WorkspaceStorageArea): File = when (area) {
        WorkspaceStorageArea.FILES -> filesDir(root)
        WorkspaceStorageArea.LINUX -> linuxDir(root)
    }

    fun cleanupAllTempDirs() {
        val roots = baseDir.listFiles()?.filter { it.isDirectory } ?: return
        for (dir in roots) {
            val root = dir.name
            if (!root.matches(ROOT_NAME_REGEX)) continue
            // 只清应用自己产生的临时文件（rootfs 安装包、解包暂存）。Rootfs 里的 /tmp 与
            // /var/tmp 归用户态程序所有, 后台任务、终端会话、包管理器都可能在用, 启动时整棵删掉
            // 会连活动文件一起清掉, 这里不再碰它们。
            deleteTempDir(tempDir(root))
        }
    }

    /** 只清理真实目录: 临时目录本身是软链时 (如 /var/tmp -> /tmp) 保留链接, 不碰它指向的内容 */
    private fun deleteTempDir(dir: File) {
        if (Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) dir.deleteRecursivelyNoFollow()
    }

    companion object {
        private const val FILES_DIR = "files"
        private const val LINUX_DIR = "linux"
        private const val TEMP_DIR = "tmp"
        const val DEFAULT_COMMAND_TIMEOUT_MS = 30_000L

        /** Rootfs 内工作区文件区的挂载点 */
        const val ROOTFS_WORKSPACE_DIR = "/workspace"

        /** Rootfs 内执行命令时的 HOME */
        const val ROOTFS_HOME_DIR = "/root"

        /** 由宿主机透传的内核伪文件系统, 只能通过 shell 访问 */
        val KERNEL_FS_MOUNTS = listOf("/dev", "/proc", "/sys")

        private val ROOT_NAME_REGEX = Regex("[A-Za-z0-9._-]+")

        /** Rootfs 是否可用, 以 /bin/sh 存在为准 */
        fun isUsableRootfs(linuxDir: File): Boolean =
            linuxDir.isDirectory && linuxDir.hasRootfsEntry("bin/sh")

        /** Rootfs 内使用的 shell: 优先 bash, 没有时 (如 Alpine minirootfs) 回退到 /bin/sh */
        fun rootfsShell(linuxDir: File): String =
            if (linuxDir.hasRootfsEntry("bin/bash")) "/bin/bash" else "/bin/sh"

        // Alpine 等发行版的 /bin/sh 是指向 /bin/busybox 的绝对路径软链, 在宿主机上解析不到目标,
        // 只有 proot 内才能正确解析, 所以软链本身存在即视为存在
        private fun File.hasRootfsEntry(path: String): Boolean {
            val entry = File(this, path)
            return entry.isFile || Files.isSymbolicLink(entry.toPath())
        }
    }
}

/** 工作区挂载的源目录不存在或无权访问; 消息是英文, 会原样交给 AI, 界面按 [targets] 自行本地化 */
class WorkspaceMountUnavailableException(
    val targets: List<String>,
) : IllegalArgumentException(
    "Mounted directories are unavailable (missing, or storage permission not granted): " +
        targets.joinToString() + ". Fix or remove them in the workspace settings."
)

/** 新建的目标已存在; 消息是英文, 界面自行本地化 */
class WorkspacePathExistsException(path: String) : IllegalArgumentException("Path already exists: $path")

/** Rootfs 内绝对路径在宿主机上的落点 */
data class RootfsLocation(
    val rootDir: File,
    val relativePath: String,
)

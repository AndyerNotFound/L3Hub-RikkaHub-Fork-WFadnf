package me.rerere.workspace

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption

/** 本机上的工作区: 文件落在 [WorkspaceManager] 管理的目录下, 命令在 PRoot Rootfs 内执行 */
class LocalWorkspaceBackend(
    private val manager: WorkspaceManager,
    private val root: String,
    private val shellCompatibilityMode: Boolean = false,
    /** 该工作区自己的挂载, 叠加在 [WorkspaceManager] 的全局挂载表之后 */
    private val extraMounts: List<WorkspaceBindMount> = emptyList(),
    /** 该工作区的安全开关, 见 [WorkspaceSecurityOptions] */
    private val security: WorkspaceSecurityOptions = WorkspaceSecurityOptions(),
) : WorkspaceBackend {
    override val layout: WorkspaceLayout = manager.layout(extraMounts)

    override fun shell(): String = manager.rootfsShell(root)

    override fun listFiles(area: WorkspaceStorageArea, path: String): List<WorkspaceFileEntry> {
        manager.ensureWorkspace(root)
        return manager.listFiles(root, path, area)
    }

    override fun readText(path: String): String {
        manager.ensureWorkspace(root)
        return manager.readText(root, path)
    }

    override fun writeText(path: String, text: String, overwrite: Boolean): WorkspaceFileEntry {
        manager.ensureWorkspace(root)
        return manager.writeText(root, path, text, overwrite)
    }

    override fun importFile(
        area: WorkspaceStorageArea,
        destinationPath: String,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry {
        manager.ensureWorkspace(root)
        return manager.importFile(root, destinationPath, area, fileName, inputStream)
    }

    override fun createDirectory(area: WorkspaceStorageArea, path: String): WorkspaceFileEntry {
        manager.ensureWorkspace(root)
        return manager.createDirectory(root, path, area)
    }

    override fun fileSize(area: WorkspaceStorageArea, path: String): Long =
        manager.fileSize(root, path, area)

    override fun exportFile(area: WorkspaceStorageArea, path: String, outputStream: OutputStream) =
        manager.exportFile(root, path, area, outputStream)

    override fun deleteFile(area: WorkspaceStorageArea, path: String, recursive: Boolean): Boolean =
        manager.deleteFile(root, path, recursive, area)

    override fun absoluteFileSize(path: String): Long {
        manager.ensureWorkspace(root)
        return manager.rootfsFileSize(root, path, extraMounts, security)
    }

    override fun exportAbsoluteFile(path: String, outputStream: OutputStream) {
        manager.ensureWorkspace(root)
        manager.exportRootfsFile(root, path, outputStream, extraMounts, security)
    }

    override fun readAbsoluteFile(path: String, maxBytes: Int): ByteArray {
        manager.ensureWorkspace(root)
        val file = manager.requireReadableRootfsFile(root, path, extraMounts, security)
        return readBoundedWorkspaceFile(path, file.length(), maxBytes) { output ->
            file.inputStream().use { it.copyTo(output) }
        }
    }

    private fun projectFile(path: String): File {
        val relative = requireNotNull(WorkspacePaths.relativeTo(layout.workspaceDir, path))
        val file = File(manager.filesDir(root).canonicalFile, relative)
        // localAbsoluteFile 同时执行路径屏蔽检查。规范路径不一致说明经过了链接或其他挂载。
        require(localAbsoluteFile(path) == file && !Files.isSymbolicLink(file.toPath()))
        return file
    }

    override fun readProjectFile(path: String, maxBytes: Int): ByteArray? {
        val file = projectFile(path)
        if (Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        require(file.isFile)
        return readBoundedWorkspaceFile(path, file.length(), maxBytes) { output ->
            Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS).use { it.copyTo(output) }
        }
    }

    override fun appendGitIgnore(directory: String, suffix: String) {
        val file = projectFile(requireNotNull(WorkspacePaths.join(directory, ".gitignore")))
        Files.newOutputStream(
            file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS,
        ).use { it.write(suffix.toByteArray(Charsets.UTF_8)) }
    }

    // 在 Rootfs 内用 shell 写入: Rootfs 里的绝对路径软链只有 PRoot 内才能正确解析
    override fun writeAbsoluteText(path: String, text: String, overwrite: Boolean): WorkspaceFileEntry {
        requireInsideWritableRoot(path)
        manager.requireOutsideAppData(root, path, manager.resolveRootfsFile(root, path, extraMounts), extraMounts, security)
        val pathArg = path.shellQuote()
        val result = runCommand(
            action = "Write file",
            command = """
                if [ -e $pathArg ] && [ ${if (overwrite) 0 else 1} = 1 ]; then
                  printf '%s\n' ${"File already exists: $path".shellQuote()} >&2
                  exit 1
                fi
                if [ -e $pathArg ] && [ ! -f $pathArg ]; then
                  printf '%s\n' ${"Path is not a file: $path".shellQuote()} >&2
                  exit 1
                fi
                parent=${'$'}(dirname -- $pathArg) || exit 1
                mkdir -p -- "${'$'}parent" || exit 1
                cat > $pathArg || exit 1
                if [ -d $pathArg ]; then entry_type=d; else entry_type=f; fi
                entry_size=${'$'}(stat -c '%s' -- $pathArg) || exit 1
                entry_mtime=${'$'}(stat -c '%Y' -- $pathArg) || exit 1
                printf '%s\0%s\0%s\0%s\0' "${'$'}entry_type" "${'$'}entry_size" "${'$'}entry_mtime" $pathArg
            """.trimIndent(),
            stdin = text.toByteArray(Charsets.UTF_8),
        )
        return result.stdout.parseEntry()
    }

    /**
     * 写入前按可写根做一次真路径校验。
     *
     * `/workspace` 下的软链可能指向 bind mount 到宿主机的目录（/skills、/upload 等）,
     * 那样「写在可写区里」实际会落到工作区之外。判定放在宿主侧用 canonicalFile 做:
     * 两边都是宿主路径, 不受 PRoot 路径翻译影响。只在路径字面上落在某个可写根下时才校验,
     * 用户显式批准写到根外的行为不受影响; 映射不出来时按原样放行。
     */
    private fun requireInsideWritableRoot(path: String) {
        val root = layout.writableRoots
            .filter { path == it || path.startsWith("$it/") }
            .maxByOrNull { it.length } ?: return
        // 可写根本身映射不出来时说明这条路径不归我们管，跳过校验
        val hostRoot = runCatching { manager.resolveRootfsFile(root, root).canonicalFile }
            .getOrNull() ?: return
        // 目标解析失败必须当成拒绝：resolveRootfsFile 内部带 jail 校验，路径经软链落到工作区
        // 之外时它抛的正是 IllegalArgumentException——那恰恰是要拦的情况。这里若按「解析不出来
        // 就放行」处理，守卫在唯一该生效的场景下会失效（软链逃逸正是这么漏过去的）。
        val target = try {
            manager.resolveRootfsFile(root, path).canonicalFile
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException(
                "Refusing to write through a symlink that leaves the writable area: $path",
                e,
            )
        }
        require(HostPaths.relativeToCanonical(hostRoot, target) != null) {
            "Refusing to write through a symlink that leaves the writable area: $path"
        }
    }

    override fun localFile(area: WorkspaceStorageArea, path: String): File {
        manager.ensureWorkspace(root)
        return manager.resolveFile(root, path, area)
    }

    override fun localAbsoluteFile(path: String): File =
        manager.resolveRootfsFile(root, path, extraMounts).also { file ->
            manager.requireOutsideAppData(root, path, file, extraMounts, security)
        }

    override fun executeCommand(
        command: String,
        cwd: String,
        timeoutMillis: Long,
        stdin: ByteArray?,
    ): WorkspaceCommandResult {
        manager.ensureWorkspace(root)
        return manager.executeCommand(
            root = root,
            command = command,
            cwd = cwd,
            timeoutMillis = timeoutMillis,
            stdin = stdin,
            shellCompatibilityMode = shellCompatibilityMode,
            extraMounts = extraMounts,
            security = security,
        )
    }

    override fun startBackgroundCommand(command: String, cwd: String, id: String): WorkspaceBackgroundCommand {
        manager.ensureWorkspace(root)
        return manager.startBackgroundCommand(
            root = root,
            command = command,
            cwd = cwd,
            id = id,
            shellCompatibilityMode = shellCompatibilityMode,
            extraMounts = extraMounts,
            security = security,
        )
    }

    private fun runCommand(action: String, command: String, stdin: ByteArray?): WorkspaceCommandResult {
        val result = executeCommand(command, cwd = "", WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS, stdin)
        if (result.timedOut) {
            error("$action timed out")
        }
        if (result.exitCode != 0) {
            val message = result.stderr.ifBlank { result.stdout }.trim()
            error(if (message.isBlank()) "$action failed with exit code ${result.exitCode}" else message)
        }
        if (result.truncated) {
            error("$action output is too large")
        }
        return result
    }

    private fun String.parseEntry(): WorkspaceFileEntry {
        val fields = split('\u0000').dropLastWhile { it.isEmpty() }
        require(fields.size == 4) { "Invalid file metadata output" }
        val (type, size, mtime, path) = fields
        return WorkspaceFileEntry(
            path = path,
            name = path.trimEnd('/').substringAfterLast('/').ifBlank { "/" },
            isDirectory = type == "d",
            sizeBytes = size.toLongOrNull() ?: error("Invalid file size: $size"),
            updatedAt = (mtime.toLongOrNull() ?: error("Invalid file mtime: $mtime")) * 1_000L,
        )
    }
}

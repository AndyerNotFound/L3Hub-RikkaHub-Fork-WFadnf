package me.rerere.workspace

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * 单个工作区的执行环境, 屏蔽本地 PRoot 与远程等不同实现。
 *
 * 路径有两套寻址方式:
 * - 存储区 + 相对路径: 应用内文件浏览器使用, 见 [WorkspaceStorageArea]
 * - 环境内绝对路径: AI 工具与 shell 看到的路径, 如 /workspace/notes.md
 *
 * 方法都是阻塞 IO, 调用方负责切到 IO 线程; 取消时会中断调用线程。
 */
interface WorkspaceBackend {
    val layout: WorkspaceLayout

    /** 执行命令实际使用的 shell 路径 */
    fun shell(): String

    fun listFiles(area: WorkspaceStorageArea, path: String): List<WorkspaceFileEntry>

    /** 读取文件区内的文本, 自带大小保护 */
    fun readText(path: String): String

    /** 写入文件区内的文本 */
    fun writeText(path: String, text: String, overwrite: Boolean): WorkspaceFileEntry

    /** 导入文件, 目标已存在时自动改名 */
    fun importFile(
        area: WorkspaceStorageArea,
        destinationPath: String,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry

    /** 新建目录, 父目录必须已存在; 同名文件或目录已存在时报错 */
    fun createDirectory(area: WorkspaceStorageArea, path: String): WorkspaceFileEntry

    fun fileSize(area: WorkspaceStorageArea, path: String): Long

    fun exportFile(area: WorkspaceStorageArea, path: String, outputStream: OutputStream)

    fun deleteFile(area: WorkspaceStorageArea, path: String, recursive: Boolean): Boolean

    fun absoluteFileSize(path: String): Long

    fun exportAbsoluteFile(path: String, outputStream: OutputStream)

    /** Read an absolute-path file with a byte limit, including files that grow during the read. */
    fun readAbsoluteFile(path: String, maxBytes: Int): ByteArray

    /** 自动加载的项目文件不得跟随软链。仅文件不存在时返回 null，读取错误不得当成空文件。 */
    fun readProjectFile(path: String, maxBytes: Int): ByteArray?

    /** 在指定项目目录追加 .gitignore 条目；不建父目录，不覆盖已有内容。 */
    fun appendGitIgnore(directory: String, suffix: String)

    /** 按环境内绝对路径写入 UTF-8 文本, 父目录不存在时自动创建; 返回的条目 path 为绝对路径 */
    fun writeAbsoluteText(path: String, text: String, overwrite: Boolean): WorkspaceFileEntry

    /** 宿主机上可直接访问的文件; 没有本地落点的环境返回 null */
    fun localFile(area: WorkspaceStorageArea, path: String): File?

    /** 按环境内绝对路径解析宿主机上的文件, 不检查是否存在; 没有本地落点的环境返回 null */
    fun localAbsoluteFile(path: String): File?

    /** 执行命令, [cwd] 为相对文件区的路径 */
    fun executeCommand(
        command: String,
        cwd: String,
        timeoutMillis: Long,
        stdin: ByteArray?,
    ): WorkspaceCommandResult

    /** 在后台启动命令并立即返回, [cwd] 为相对文件区的路径; 只在支持 [WorkspaceCapabilities.backgroundShell] 的环境可用 */
    fun startBackgroundCommand(command: String, cwd: String, id: String): WorkspaceBackgroundCommand =
        throw UnsupportedOperationException("Background commands are not supported in this workspace")
}

/** 工作区在执行环境内的目录约定 */
data class WorkspaceLayout(
    /** 文件区在环境内的绝对路径, 也是 shell 的默认工作目录 */
    val workspaceDir: String,
    /** AI 写入时免强制审批的目录 */
    val writableRoots: List<String>,
    /** AI 写入时需要审批的挂载目录; 嵌套在 [writableRoots] 里时以更深的那一层为准 */
    val approvalRoots: List<String> = emptyList(),
) {
    /** 存储区内的相对路径转成环境内的绝对路径 */
    fun absolutePath(area: WorkspaceStorageArea, path: String): String =
        WorkspacePaths.join(rootOf(area), path)
            ?: throw IllegalArgumentException("Path escapes the workspace root: $path")

    internal fun rootOf(area: WorkspaceStorageArea): String = when (area) {
        WorkspaceStorageArea.FILES -> workspaceDir
        WorkspaceStorageArea.LINUX -> "/"
    }

    /** 文件区内的绝对路径转成相对文件区的路径, 不在文件区内时原样返回 */
    fun relativeToWorkspace(path: String): String =
        WorkspacePaths.relativeTo(workspaceDir, path) ?: path

    /** 是否落在文件区内, 按目录边界判断 */
    fun contains(path: String): Boolean = WorkspacePaths.contains(workspaceDir, path)

    /** 按最长匹配的目录判断: 例如 /a 免审批、/a/b 需审批时, /a/b 下的路径需要审批 */
    fun isWritable(path: String): Boolean {
        val normalized = WorkspacePaths.normalize(path) ?: return false
        val writable = writableRoots.deepestMatchOf(normalized) ?: return false
        val approval = approvalRoots.deepestMatchOf(normalized) ?: return true
        return writable > approval
    }

    /** 命中的目录里最深的一个, 返回规范化后的长度用于比较深浅 */
    private fun List<String>.deepestMatchOf(normalized: String): Int? =
        mapNotNull { root ->
            WorkspacePaths.normalize(root)
                ?.takeIf { normalized == it || normalized.startsWith("$it/") }
                ?.length
        }.maxOrNull()
}

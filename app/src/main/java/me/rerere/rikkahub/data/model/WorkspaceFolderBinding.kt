package me.rerere.rikkahub.data.model

import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.workspace.WorkspacePathMask
import me.rerere.workspace.WorkspacePaths

/**
 * 会话绑定的「工作区内文件夹」的存储口径与换算。
 *
 * [Conversation.workspaceFolderBindings] 的 key 是工作区 id，值是**环境内规范化绝对路径**集合
 * （例如本地文件区 `/workspace/src`、Rootfs 目录 `/root/project`、远端 `/home/u/proj/docs`）。
 * 存绝对路径而不是文件区相对路径，是因为选择器复用了工作区文件浏览页，既能挑文件区（FILES）里的目录，
 * 也能挑 Rootfs / 远端根目录（LINUX）下的目录。
 *
 * 绑定目录只影响两件事：写进系统提示词告诉模型本会话关注哪些目录，以及指定默认工作目录（CWD）。
 * 它不收窄工具权限。默认 CWD 仍存进 [Conversation.workspaceCwds]，沿用文件区相对路径口径，
 * 且只有落在文件区内的目录才能作为默认 CWD（Shell 的 `cwd` 本身按文件区解析）。
 */
object WorkspaceFolderBinding {
    /** 规范化环境内绝对路径；非绝对路径、含 NUL 或向上越过 `/` 时返回 null。 */
    fun normalizeAbsolute(path: String?): String? =
        path?.let { WorkspacePaths.normalize(it) }

    /** 规范化并去重、排序，保证落库 JSON 与提示词输出顺序稳定。 */
    fun normalizeSet(paths: Iterable<String>): Set<String> =
        paths.mapNotNull(::normalizeAbsolute).toSortedSet()

    /**
     * 清洗整张绑定表：丢弃非法/空集合，并按 key 排序；传入 [boundWorkspaceIds] 时只保留当前生效的工作区。
     */
    fun effectiveBindings(
        bindings: Map<String, Set<String>>,
        boundWorkspaceIds: Collection<String>? = null,
    ): Map<String, Set<String>> {
        val allowed = boundWorkspaceIds?.toSet()
        val result = linkedMapOf<String, Set<String>>()
        bindings.toSortedMap().forEach { (workspaceId, paths) ->
            if (allowed != null && workspaceId !in allowed) return@forEach
            val normalized = normalizeSet(paths)
            if (normalized.isNotEmpty()) result[workspaceId] = normalized
        }
        return result
    }

    /** 文件区内绝对路径转文件区相对路径；文件区根返回 `""`，不在文件区内返回 null。 */
    fun filesRelative(workspaceDir: String, absoluteFolder: String?): String? {
        val absolute = normalizeAbsolute(absoluteFolder) ?: return null
        return WorkspacePaths.relativeTo(workspaceDir, absolute)
    }

    /**
     * 默认目录（环境绝对路径）转 `workspaceCwds` 的文件区相对值；
     * 文件区根目录返回 null（未覆写 CWD 时本来就落在文件区根），不在文件区内的目录也返回 null。
     */
    fun defaultCwdRelative(workspaceDir: String, defaultAbsoluteFolder: String?): String? =
        filesRelative(workspaceDir, defaultAbsoluteFolder)?.ifEmpty { null }

    /** 提示词与界面共用的展示路径，遵循工作区的路径掩盖设置。 */
    fun displayPath(workspace: WorkspaceEntity, absolutePath: String): String {
        val normalized = normalizeAbsolute(absolutePath) ?: absolutePath
        return WorkspacePathMask.displayPath(workspace.workspaceDir(), normalized, workspace.pathMaskEnabled)
    }

    /** 用已经按路径掩盖设置展示的根路径，拼出同一展示域的目录路径。 */
    fun displayPath(displayRoot: String, absolutePath: String): String {
        val normalized = normalizeAbsolute(absolutePath) ?: return absolutePath
        val root = normalizeAbsolute(displayRoot) ?: return absolutePath
        val relative = WorkspacePaths.relativeTo(root, normalized) ?: return absolutePath
        return if (relative.isEmpty()) displayRoot else displayRoot.trimEnd('/') + "/$relative"
    }

    /** 当前默认工作目录在界面上的展示路径；未设置时显示文件区根目录。 */
    fun displayDefaultPath(workspace: WorkspaceEntity, relativeCwd: String?): String {
        val relative = WorkspaceCwd.normalize(workspace.workspaceDir(), relativeCwd)
        val absolute = WorkspaceCwd.absolute(workspace.workspaceDir(), relative)
        return displayPath(workspace, absolute)
    }

    /** 会话目录条目的摘要。标签由调用方传入，避免在数据层访问 Compose 或资源。 */
    fun summary(
        selectedFolderCount: Int,
        defaultPath: String?,
        rootLabel: String,
        noSelectionLabel: String,
        noDefaultLabel: String,
    ): String {
        val folders = when {
            selectedFolderCount <= 0 -> noSelectionLabel
            defaultPath == null -> noDefaultLabel
            else -> selectedFolderCount.toString()
        }
        return "$folders · ${defaultPath ?: rootLabel}"
    }
}

/**
 * 应用某个工作区在某会话上的目录选择；[defaultCwdRelative] 是文件区相对路径（null/空白 = 文件区根）。
 *
 * 旧版单工作区的 [Conversation.workspaceCwd] 会先并入 [Conversation.workspaceCwds] 再置空，
 * 避免清掉某个工作区的 CWD 后又被旧字段兜底「复活」。无变化时返回 null。
 */
fun Conversation.withWorkspaceFolderSelection(
    workspaceId: String,
    primaryWorkspaceId: String?,
    folders: Set<String>,
    defaultCwdRelative: String?,
): Conversation? {
    val normalizedFolders = WorkspaceFolderBinding.normalizeSet(folders)
    val nextBindings = WorkspaceFolderBinding.effectiveBindings(
        if (normalizedFolders.isEmpty()) {
            workspaceFolderBindings - workspaceId
        } else {
            workspaceFolderBindings + (workspaceId to normalizedFolders)
        },
    )
    val cleanRelative = defaultCwdRelative
        ?.replace('\\', '/')
        ?.trim()
        ?.trim('/')
        ?.takeIf { it.isNotEmpty() && it != "." && it.split('/').none { segment -> segment == ".." || segment.isEmpty() } }
    val baseCwds = WorkspaceCwd.effectiveCwds(workspaceCwd, workspaceCwds, primaryWorkspaceId)
    val nextCwds = if (cleanRelative == null) baseCwds - workspaceId else baseCwds + (workspaceId to cleanRelative)
    val merged = copy(
        workspaceCwd = null,
        workspaceCwds = nextCwds,
        workspaceFolderBindings = nextBindings,
    )
    return if (merged == this) null else merged
}

package me.rerere.rikkahub.data.ai.transformers

import android.util.Log
import kotlinx.coroutines.CancellationException
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ContextInjection
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.WORKSPACE_SHELL_TOOL_NAME
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.SandboxWorkspaceSettings
import me.rerere.rikkahub.data.model.WorkspaceCwd
import me.rerere.rikkahub.data.model.WorkspaceFolderBinding
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.workspace.AGENT_MD_OVERRIDE_PATH
import me.rerere.rikkahub.data.workspace.AgentMdSource
import me.rerere.workspace.WorkspaceLayout
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspacePathMask
import me.rerere.workspace.WorkspacePaths
import me.rerere.workspace.WorkspaceShellStatus
import java.util.concurrent.ConcurrentHashMap

/**
 * Workspace 系统提示注入转换器
 *
 * 当助手绑定了一个 shell 已就绪的 workspace 时, 在系统提示词中追加一段引导,
 * 让模型了解 workspace 环境与 workspace_* 工具的使用方式。
 * 提示中包含实际使用的 shell 与发行版, 避免模型默认按 bash / apt 来写命令。
 * 按工作区开关读取 AGENT.md / AGENTS.md 或手填覆盖，指令内容不随远程环境缓存。
 * shell 与发行版读到一次后缓存 (见 [RemoteEnvironmentCache]),
 * 连不上时只注入一段说明, 不阻塞对话。
 */
class WorkspaceReminderTransformer(
    private val workspaceRepository: WorkspaceRepository,
) : InputMessageTransformer {
    private val remoteEnvironments = RemoteEnvironmentCache()

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        val workspaceIds = ctx.assistant.allWorkspaceIds.map { it.toString() }
        if (workspaceIds.isEmpty()) return messages
        val boundFoldersByWorkspace = WorkspaceFolderBinding.effectiveBindings(
            ctx.workspaceFolderBindings,
            workspaceIds,
        )

        val prompts = buildList<Pair<WorkspaceEntity, String>> {
            workspaceIds.forEach { workspaceId ->
                val workspace = workspaceRepository.getById(workspaceId) ?: return@forEach
                val storedCwd = ctx.workspaceCwds[workspaceId]
                // 手填指令无需连接或文件工具。远程不可达时不再为找文件反复重连。
                suspend fun addPrompt(prompt: String, tools: Set<String> = emptySet(), offline: Boolean = false) {
                    val avoidAccess = offline || workspace.capabilities().startsOnAccess
                    val source = if (avoidAccess && workspace.agentMdOverride.isBlank()) null else {
                        workspaceRepository.agentMdSource(workspace, storedCwd)
                    }
                    if (ctx.syncAgentMdGitIgnore && workspace.agentMdGitIgnore && source?.path != null) {
                        workspaceRepository.syncAgentMdGitIgnore(workspace, source.path)
                    }
                    val instructions = buildAgentMdPrompt(workspace, source, tools)
                    add(workspace to (prompt + instructions))
                    ctx.onInjection?.let { record ->
                        record(ContextInjection(ContextInjection.Kind.WORKSPACE, workspace.name))
                        if (instructions.isNotEmpty()) record(workspace.agentMdReceipt(source?.path))
                    }
                }
                // 没就绪的工作区不注册工具（见 ChatToolFactory）。什么都不说会让模型
                // 只看到「没有这个工具」而不知道原因，这里明确告诉它工作区存在但不可用。
                if (workspace.shellStatus != WorkspaceShellStatus.READY.name) {
                    addPrompt(buildNotReadyPrompt(workspace))
                    return@forEach
                }
                val layout = workspaceRepository.layout(workspace) ?: return@forEach
                val tools = ctx.workspaceToolNames[workspaceId].orEmpty()
                if (tools.isEmpty()) {
                    addPrompt(buildNoToolsPrompt(workspace))
                    return@forEach
                }
                val cwd = WorkspaceCwd.normalize(layout.workspaceDir, storedCwd)
                // 没设置时提示词里不提工作目录；设置了才拼成执行环境里的绝对路径
                val cwdPath = cwd?.let { WorkspaceCwd.absolute(layout.workspaceDir, it) }

                val prompt: String
                if (workspace.isSandbox()) {
                    // Reading the prompt or conversation details must not start a metered session.
                    prompt = buildRemoteWorkspacePrompt(
                        workspace = workspace,
                        layout = layout,
                        shell = null,
                        distro = null,
                        cwd = cwdPath,
                        boundFolders = boundFoldersByWorkspace[workspaceId].orEmpty(),
                        tools = tools,
                    )
                } else if (workspace.isSsh()) {
                    val environmentResult = remoteEnvironments.get(workspaceId, workspace.sshConfig ?: workspace.sandboxConfig) {
                        // shell 探测需要连接, 失败时不再读发行版, 以免再等一次超时
                        RemoteEnvironment(
                            shell = workspaceRepository.shell(workspace),
                            distro = readDistroName(workspace),
                        )
                    }
                    if (environmentResult.isFailure) {
                        val error = environmentResult.exceptionOrNull()
                            ?: IllegalStateException("Workspace unreachable: $workspaceId")
                        Log.w("WorkspaceReminder", "Workspace unreachable: $workspaceId", error)
                        addPrompt(buildUnreachablePrompt(workspace, layout, error), offline = true)
                        return@forEach
                    }
                    val environment = environmentResult.getOrThrow()
                    prompt = buildRemoteWorkspacePrompt(
                        workspace = workspace,
                        layout = layout,
                        shell = environment.shell,
                        distro = environment.distro,
                        cwd = cwdPath,
                        boundFolders = boundFoldersByWorkspace[workspaceId].orEmpty(),
                        tools = tools,
                    )
                } else {
                    prompt = buildWorkspacePrompt(
                        workspace = workspace,
                        shell = if (WORKSPACE_SHELL_TOOL_NAME in tools) workspaceRepository.shell(workspace) else null,
                        distro = readDistroName(workspace),
                        cwd = cwdPath,
                        boundFolders = boundFoldersByWorkspace[workspaceId].orEmpty(),
                        tools = tools,
                    )
                }
                val links = fileLinksLine(
                    workspace.displayWorkspaceDir(),
                    canOpen = workspaceId == ctx.assistant.primaryWorkspaceId?.toString() && !workspace.pathMaskEnabled,
                    showsImages = workspace.capabilities().localFiles,
                )
                addPrompt("$prompt\n$links", tools)
            }
        }
        if (prompts.isEmpty()) return messages

        val prompt = buildString {
            if (workspaceIds.size > 1) {
                appendLine("<workspaces>")
                appendLine(
                    "The assistant is bound to multiple workspaces. Check each tool's description for the workspace IDs it accepts."
                )
                prompts.forEach { (workspace, _) ->
                    appendLine("- ${workspace.id} — ${workspace.name}")
                }
                appendLine(
                    "For tools with a `workspace` parameter, the default is \"${workspaceIds.first()}\". " +
                        "If the tool is unavailable there, explicitly specify an allowed workspace."
                )
                appendLine("</workspaces>")
                appendLine()
            }
            prompts.forEachIndexed { index, (_, block) ->
                if (index > 0) appendLine()
                append(block)
            }
        }
        return messages.withPrompt(prompt)
    }

    // 追加到第一条 system 消息; 若不存在则插入一条
    private fun List<UIMessage>.withPrompt(prompt: String): List<UIMessage> {
        val systemIndex = indexOfFirst { it.role == MessageRole.SYSTEM }
        return if (systemIndex >= 0) {
            toMutableList().apply {
                this[systemIndex] = this[systemIndex]
                    .appendText("\n\n$prompt")
                    .copy(isSynthetic = true)
            }
        } else {
            listOf(UIMessage.system(prompt).copy(isSynthetic = true)) + this
        }
    }

    private suspend fun readDistroName(workspace: WorkspaceEntity): String? =
        OS_RELEASE_PATHS.firstNotNullOfOrNull { path ->
            readRootfsText(workspace, path, MAX_OS_RELEASE_BYTES)?.let(::parseOsReleaseName)
        }

    // Missing, oversized, or unreadable files should not prevent prompt generation.
    private suspend fun readRootfsText(workspace: WorkspaceEntity, path: String, maxBytes: Int): String? =
        try {
            workspaceRepository.readAbsoluteFile(workspace, path, maxBytes)
                .toString(Charsets.UTF_8)
                .takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("WorkspaceReminder", "Skipping workspace file: $path", e)
            null
        }

    private companion object {
        const val MAX_OS_RELEASE_BYTES = 16 * 1024
        val OS_RELEASE_PATHS = listOf("/etc/os-release", "/usr/lib/os-release")
    }
}

internal fun buildAgentMdPrompt(
    workspace: WorkspaceEntity,
    source: AgentMdSource?,
    tools: Set<String>,
): String {
    if (!workspace.agentMdEnabled || source == null) return ""
    val label = source.path?.let(workspace::displayPath) ?: "AGENT.md (workspace settings)"
    val editable = source.path == null && workspace.agentMdOverride.isNotBlank() &&
        workspace.agentMdAllowEdit && "workspace_edit_file" in tools
    return buildString {
        appendLine()
        appendLine()
        appendLine("<workspace_instructions>")
        appendLine("Follow these instructions for workspace ${workspace.id}. Source: $label.")
        appendLine("Project AGENT.md and AGENTS.md files are read-only. Do not modify them by any means.")
        if (editable) {
            appendLine("Only the in-app workspace instructions below are editable. " +
                "Use workspace_edit_file with path `$AGENT_MD_OVERRIDE_PATH` to modify them.")
        } else {
            appendLine("These instructions are read-only.")
        }
        appendLine(source.content)
        append("</workspace_instructions>")
    }
}

/** 回执会随历史长期保存，即便当时关闭了路径掩盖也不写入真实根目录。 */
internal fun WorkspaceEntity.agentMdReceipt(path: String?): ContextInjection = ContextInjection(
    kind = ContextInjection.Kind.AGENT_MD,
    name = name,
    path = path?.let {
        val relative = WorkspacePaths.relativeTo(workspaceDir(), it) ?: it.substringAfterLast('/')
        WorkspacePathMask.ROOT + relative
    },
)

/** 远程工作区提示词里描述的执行环境 */
internal data class RemoteEnvironment(val shell: String, val distro: String?)

/**
 * 按工作区缓存远程执行环境。
 *
 * 读一次要好几次网络往返, 而每一步请求都要构建提示词; 远程环境很少变化, 读到后就一直沿用, 直到连接配置改变。
 * 连不上的结果只保留 [failureTtlMillis]: 期间的后续步骤不必每步都等连接超时, 过期后再重新尝试。
 */
internal class RemoteEnvironmentCache(
    private val failureTtlMillis: Long = DEFAULT_FAILURE_TTL_MS,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Entry(val config: String?, val result: Result<RemoteEnvironment>, val loadedAt: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    suspend fun get(
        workspaceId: String,
        config: String?,
        load: suspend () -> RemoteEnvironment,
    ): Result<RemoteEnvironment> {
        entries[workspaceId]
            ?.takeIf { it.config == config && (it.result.isSuccess || now() - it.loadedAt < failureTtlMillis) }
            ?.let { return it.result }
        val result = try {
            Result.success(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        entries[workspaceId] = Entry(config, result, now())
        return result
    }

    private companion object {
        const val DEFAULT_FAILURE_TTL_MS = 60_000L
    }
}

private const val MAX_DISTRO_NAME_LENGTH = 80

/** 从 os-release 内容中取发行版名称, 优先 PRETTY_NAME, 其次 NAME + VERSION_ID */
internal fun parseOsReleaseName(content: String): String? {
    val values = content.lineSequence()
        .map { it.trim() }
        .filter { !it.startsWith("#") && it.indexOf('=') > 0 }
        .associate { line ->
            line.substringBefore('=') to line.substringAfter('=').trim().removeSurrounding("\"").removeSurrounding("'")
        }
    val name = values["PRETTY_NAME"]?.takeIf { it.isNotBlank() }
        ?: listOfNotNull(values["NAME"], values["VERSION_ID"]).joinToString(" ")
    // 内容来自 Rootfs 内的文件, 拼进系统提示前去掉控制字符并限制长度
    return name.filterNot { it.isISOControl() }.trim().take(MAX_DISTRO_NAME_LENGTH).ifBlank { null }
}

private fun buildWorkspacePrompt(
    workspace: WorkspaceEntity,
    shell: String?,
    distro: String?,
    cwd: String?,
    boundFolders: Set<String>,
    tools: Set<String>,
): String = buildString {
    val filesRoot = workspace.displayWorkspaceDir()
    appendLine("<workspace>")
    appendLine(
        "You have access to a persistent Linux workspace named \"${workspace.name}\", running in a sandboxed proot rootfs environment."
    )
    appendLine(
        "- The workspace files area is mounted at `$filesRoot`. Use it as your working directory; files written there persist across turns of this conversation."
    )
    if (workspace.pathMaskEnabled) {
        appendLine(
            "- `$filesRoot` is a masked alias for the workspace files root. The real path is only used inside execution; " +
                "address that root with `~/...` in workspace tool parameters, and use `cwd`/relative paths for workspace_shell."
        )
    }
    appendWorkspaceSecurityLines(workspace)
    appendLine(
        "- All paths passed to workspace tools must be absolute and inside the Rootfs (for example `$filesRoot/notes.md`)."
    )
    if (distro != null) {
        appendLine("- The Rootfs distribution is $distro.")
    }
    if (shell != null) appendShellLine(shell)
    appendAvailableWorkspaceTools(tools)
    if ("workspace_shell_output" in tools) {
        appendLine(
            "- For long-running commands, use `run_in_background` rather than appending `&`. Wait for the completion notice instead of polling."
        )
    }
    appendLine(
        "- The skills directory is mounted at `/skills`. Each skill is a subdirectory `/skills/<skill-name>/` containing a `SKILL.md` (with `name` and `description` frontmatter) plus any supporting files. Read a skill's `SKILL.md` before using it, and follow its instructions."
    )
    appendLine(
        "- Built-in skills shipped with the app are mounted at `/builtin_skills/<skill-name>/` with the same layout. Treat `/builtin_skills` as READ-ONLY: you may read files and run scripts there, but never modify, overwrite, or delete anything. A skill in `/skills` with the same name overrides the built-in one."
    )
    appendLine(
        "- Files the user uploaded are mounted at `/upload`. Treat `/upload` as READ-ONLY: read uploaded files from `/upload/<file-name>`, but never modify, overwrite, or delete anything there. If you need to change an uploaded file, copy it into `$filesRoot` first and edit the copy."
    )
    val storageMounts = workspace.storageMountList()
    if (storageMounts.isNotEmpty()) {
        appendLine(
            "- The user mounted these directories from the phone's shared storage at the same paths, so files there are the user's real files (also visible to other apps). Be careful when modifying or deleting anything there:"
        )
        storageMounts.forEach { mount ->
            appendLine("  - `${mount.path}`")
        }
        // 实测: 共享存储 (FUSE) 拒绝建软链接, PRoot 的 link2symlink 用软链接模拟硬链接, 所以两种链接都会失败;
        // git 建硬链接失败后会改用重命名, 可以正常提交
        appendLine(
            "  These directories are on Android shared storage, which supports neither symbolic nor hard links. `ln` fails there with a permission error. Tools that rely on links (such as package managers that create symlinks) can break there, so run them in `$filesRoot` and copy the results back."
        )
    }
    if (!cwd.isNullOrBlank()) {
        val displayCwd = WorkspacePathMask.displayPath(WorkspaceManager.ROOTFS_WORKSPACE_DIR, cwd, workspace.pathMaskEnabled)
        appendLine(
            "- Current working directory: `$displayCwd`. Use this as the default context for file operations and shell commands."
        )
    }
    appendBoundFoldersLines(workspace, boundFolders)
    append("</workspace>")
}

private fun buildRemoteWorkspacePrompt(
    workspace: WorkspaceEntity,
    layout: WorkspaceLayout,
    shell: String?,
    distro: String?,
    cwd: String?,
    boundFolders: Set<String>,
    tools: Set<String>,
): String = buildString {
    val address = workspace.sshSettings()?.let { "${it.username}@${it.host}" } ?: "the remote host"
    val filesRoot = workspace.displayWorkspaceDir()
    appendLine("<workspace>")
    val sandbox = workspace.sandboxSettings()
    if (sandbox != null) {
        appendLine("You have access to a remote cloud sandbox named ${workspace.name}.")
        appendLine(sandboxPortsLine(sandbox))
    } else {
        appendLine("You have access to a remote workspace named ${workspace.name}, reached over SSH as `$address`.")
    }
    appendLine(
        "- The workspace directory is `$filesRoot`. Use it as your working directory; files written there persist across turns of this conversation."
    )
    appendLine(
        "- All paths passed to workspace tools must be absolute paths on the remote machine (for example `$filesRoot/notes.md`)."
    )
    if (workspace.pathMaskEnabled) {
        appendLine(
            "- `$filesRoot` is a masked alias for the workspace files root. The real remote path is only used inside execution; " +
                "address that root with `~/...` in workspace tool parameters, and use `cwd`/relative paths for workspace_shell."
        )
    }
    if (workspace.commandInterceptEnabled) {
        appendLine(
            "- Command interception is on for this workspace: matching commands are rejected before execution. " +
                "Treat that rejection as a user-configured rule, not a command failure to work around."
        )
    }
    if (sandbox == null) appendLine(
        "- This is not a sandbox: commands run with the SSH user's real permissions and can affect other data and services on the machine. Avoid destructive or system-wide changes unless the user asks for them."
    )
    if (distro != null) {
        appendLine("- The remote operating system is $distro.")
    }
    if (shell != null && WORKSPACE_SHELL_TOOL_NAME in tools) appendShellLine(shell)
    appendAvailableWorkspaceTools(tools)
    if (!cwd.isNullOrBlank()) {
        val displayCwd = WorkspacePathMask.displayPath(layout.workspaceDir, cwd, workspace.pathMaskEnabled)
        appendLine(
            "- Current working directory: `$displayCwd`. Use this as the default context for file operations and shell commands."
        )
    }
    appendBoundFoldersLines(workspace, boundFolders)
    append("</workspace>")
}

/** 把会话绑定的文件夹写进提示词；只声明关注范围，不暗示其他目录不可访问。排序固定，避免破坏提示词缓存。 */
internal fun StringBuilder.appendBoundFoldersLines(
    workspace: WorkspaceEntity,
    boundFolders: Set<String>,
) {
    val sorted = WorkspaceFolderBinding.normalizeSet(boundFolders)
    if (sorted.isEmpty()) return
    appendLine(
        "- Bound folders for this conversation (user-selected focus folders: prefer reading, searching, and editing " +
            "under them unless the user asks otherwise; other workspace paths remain accessible):"
    )
    sorted.forEach { folder ->
        val display = WorkspaceFolderBinding.displayPath(workspace, folder)
        val outsideFilesRoot = WorkspacePaths.relativeTo(workspace.workspaceDir(), folder) == null
        val suffix = if (outsideFilesRoot) {
            " (outside the workspace files root; pass this absolute path to file/search tools)"
        } else {
            ""
        }
        appendLine("  - `$display`$suffix")
    }
}

/**
 * 把工作区的安全开关告诉模型。
 *
 * 关掉联网时, 命令失败的原因往往是 `EACCES`, 不说明的话模型会反复重试或改用别的联网方式;
 * 路径屏蔽时, 让它知道读不到应用私有目录是设置而不是故障, 免得把「读不到」当成文件不存在。
 */
private fun StringBuilder.appendWorkspaceSecurityLines(workspace: WorkspaceEntity) {
    if (!workspace.allowNetwork) {
        appendLine(
            "- Network access is turned off for this workspace: commands and terminals started from now on cannot open network sockets. " +
                "Do not retry with curl/wget/git clone/package managers or work around it; ask the user to turn \"allow workspace network\" back on if the task needs the network."
        )
    }
    if (workspace.pathShieldEnabled) {
        appendLine(
            "- The path shield is on: paths that lead into the app's private data are not available. " +
                "Treat a refusal there as a setting, not a missing file, and do not try to reach it through /proc, symlinks or mounted directories."
        )
    }
    if (workspace.pathMaskEnabled) {
        appendLine(
            "- Path masking is on: the workspace files root is presented as ~/ and its children as ~/..., " +
                "and the tools accept those aliases back. Use the masked paths in replies when referring to files."
        )
    }
    if (workspace.commandInterceptEnabled) {
        appendLine(
            "- Command interception is on for this workspace: matching commands are rejected before execution. " +
                "Treat that rejection as a user-configured rule, not a command failure to work around."
        )
    }
}

private fun StringBuilder.appendAvailableWorkspaceTools(tools: Set<String>) {
    appendLine("- Available tools for this workspace: ${tools.joinToString { "`$it`" }}.")
    if ("workspace_read_file" in tools) {
        appendLine("- Use `offset` and `limit` to read files in pages; check `totalLines` to see what's left.")
    }
    if ("workspace_edit_file" in tools) {
        appendLine("- Prefer `workspace_edit_file` for targeted edits over rewriting whole files.")
    }
}

private fun buildNoToolsPrompt(workspace: WorkspaceEntity): String = buildString {
    appendLine("<workspace>")
    appendLine("No workspace tools are available for \"${workspace.name}\" (${workspace.id}) in this request.")
    appendLine("Do not claim to have inspected or changed anything there, or silently use a different workspace instead.")
    append("</workspace>")
}

private fun buildNotReadyPrompt(workspace: WorkspaceEntity): String =
    buildString {
        appendLine("<workspace>")
        appendLine(
            "You are bound to a workspace named \"${workspace.name}\" (${workspace.displayWorkspaceDir()}), " +
                "but it is not ready yet: status=${workspace.shellStatus}."
        )
        appendLine(
            "- None of the workspace_* tools are registered for it. Do not claim to have read, searched or changed anything there."
        )
        appendLine(
            "- If the user expects files in this workspace, tell them the Rootfs installation (or the connection) still has to finish."
        )
        append("</workspace>")
    }

internal fun fileLinksLine(dir: String, canOpen: Boolean, showsImages: Boolean): String {
    if (!canOpen) {
        return "- The user cannot open links to files in this workspace, so do not write any. Mention the file path as plain text instead."
    }
    val images = if (showsImages) {
        "Show images inline with `![description]($dir/chart.png)`."
    } else {
        "Images in this workspace cannot be shown inline, so link to them as well."
    }
    return "- To hand a file to the user, link to it in your reply with its absolute path, for example `[report.html]($dir/report.html)`. " +
        "The user can tap the link to open the file. " +
        "Put paths that contain spaces in angle brackets: `[my report](<$dir/my report.html>)`. $images"
}

internal fun sandboxPortsLine(settings: SandboxWorkspaceSettings): String = if (settings.publicAccess) {
    "- A server listening on a port in the sandbox can be opened at `https://<port>-<sandbox host>`. " +
        "Get the host with `echo \$SANDBOX_HOST`, make the server listen on 0.0.0.0, and give the user the complete link. " +
        "Anyone who has the link can open it, so never serve secrets or an unprotected admin interface. " +
        "The link stops working about ${settings.idleMinutes} minutes after your last tool call, because visits do not keep the sandbox running. Tell the user this."
} else {
    "- Servers in the sandbox cannot be reached from outside it, so do not give the user links to them. " +
        "If the user wants to open one, tell them to turn on public port access in the settings of this workspace. " +
        "An existing sandbox has to be reset first, which deletes its files."
}

private fun buildUnreachablePrompt(workspace: WorkspaceEntity, layout: WorkspaceLayout, error: Throwable): String =
    buildString {
        val address = workspace.sshSettings()?.let { "${it.username}@${it.host}" }
        appendLine("<workspace>")
        appendLine(
            "You are bound to a workspace named \"${workspace.name}\"" +
                (address?.let { " on `$it`" } ?: "") +
                " with directory `${workspace.displayWorkspaceDir()}`, but it is currently unreachable: ${error.message}"
        )
        appendLine(
            "- Workspace tools will fail until the connection is restored. If the user asks you to work in the workspace, tell them it is unreachable."
        )
        append("</workspace>")
    }

private fun StringBuilder.appendShellLine(shell: String) {
    if (shell.substringAfterLast('/') == "bash") {
        appendLine("- `workspace_shell` runs commands with `$shell`.")
    } else {
        appendLine(
            "- `workspace_shell` runs commands with `$shell`, a POSIX shell. Bash is not installed, so avoid bash-only syntax such as arrays, here-strings (`<<<`) and brace expansion."
        )
    }
}

private fun UIMessage.appendText(extra: String): UIMessage {
    val updatedParts = parts.toMutableList()
    val firstTextIndex = updatedParts.indexOfFirst { it is UIMessagePart.Text }
    if (firstTextIndex >= 0) {
        val text = updatedParts[firstTextIndex] as UIMessagePart.Text
        updatedParts[firstTextIndex] = text.copy(text = text.text + extra)
    } else {
        updatedParts.add(UIMessagePart.Text(extra))
    }
    return copy(parts = updatedParts)
}

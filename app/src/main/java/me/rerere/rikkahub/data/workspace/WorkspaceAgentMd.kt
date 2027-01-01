package me.rerere.rikkahub.data.workspace

import kotlinx.coroutines.CancellationException
import me.rerere.workspace.WorkspacePaths

internal const val AGENT_MD_MAX_BYTES = 64 * 1024
internal const val AGENT_MD_OVERRIDE_PATH = "@AGENT.md"

internal enum class AgentMdFile(val names: List<String>) {
    AUTO(listOf("AGENT.md", "AGENTS.md")),
    AGENT(listOf("AGENT.md")),
    AGENTS(listOf("AGENTS.md"));

    companion object {
        fun from(value: String): AgentMdFile = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

/** path 为空表示用户手填的工作区全局指令，不对应磁盘文件。 */
internal data class AgentMdSource(val path: String?, val content: String)

internal fun isAgentMdPath(path: String): Boolean = path.substringAfterLast('/') in AgentMdFile.AUTO.names

internal fun String.fitsAgentMdLimit(): Boolean = length <= AGENT_MD_MAX_BYTES &&
    toByteArray(Charsets.UTF_8).size <= AGENT_MD_MAX_BYTES

/** 仅未选择目录时默认工作区根。失效的旧 SSH 路径不能悄悄改读（或写入）其他目录。 */
internal fun agentMdDirectory(workspaceDir: String, cwd: String?): String? {
    val raw = cwd.orEmpty().replace('\\', '/').trim()
    val path = if (raw.startsWith('/')) WorkspacePaths.normalize(raw) else WorkspacePaths.join(workspaceDir, raw)
    return path?.takeIf { WorkspacePaths.contains(workspaceDir, it) }
}

/** 设置预览与注入共用。只读选中的 PWD，不遍历父目录，也不合并不同文件。 */
internal suspend fun resolveAgentMd(
    workspaceDir: String,
    cwd: String?,
    overrideText: String,
    file: AgentMdFile,
    read: suspend (String) -> String?,
): AgentMdSource? {
    if (overrideText.isNotBlank()) {
        return overrideText.takeIf { it.fitsAgentMdLimit() }?.let { AgentMdSource(null, it) }
    }
    val pwd = agentMdDirectory(workspaceDir, cwd) ?: return null
    for (name in file.names) {
        val path = WorkspacePaths.join(pwd, name) ?: continue
        val text = try {
            read(path)?.removePrefix("\uFEFF")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 缺失、不可读或超限跳过，自动模式仍可使用同目录的 AGENTS.md。
            null
        }
        if (!text.isNullOrBlank() && text.fitsAgentMdLimit()) return AgentMdSource(path, text)
    }
    return null
}

/** 只追加缺失的目录锚定规则。保留注释、原有内容及换行格式，反复读取不重复追加。 */
internal fun agentMdIgnoreSuffix(existing: String): String {
    val lines = existing.removePrefix("\uFEFF").lineSequence().map { it.trimEnd() }.toSet()
    val missing = AgentMdFile.AUTO.names.map { "/$it" }.filterNot { it in lines }
    if (missing.isEmpty()) return ""
    val eol = if ("\r\n" in existing) "\r\n" else "\n"
    val separator = if (existing.isEmpty() || existing.endsWith('\n')) "" else eol
    return missing.joinToString(separator = eol, prefix = separator, postfix = eol)
}

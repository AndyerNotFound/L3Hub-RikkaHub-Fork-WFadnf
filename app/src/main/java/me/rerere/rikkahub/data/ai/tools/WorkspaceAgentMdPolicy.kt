package me.rerere.rikkahub.data.ai.tools

import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.workspace.isAgentMdPath

/** 项目文档始终只读。全局指令不是实际文件，只能通过专用的虚拟地址编辑。 */
internal fun requireWritableProjectPath(path: String) {
    check(!isAgentMdPath(path)) { "Project AGENT.md and AGENTS.md files are read-only." }
}

internal fun WorkspaceEntity.editableAgentMdOverride(): String {
    check(agentMdEnabled && agentMdAllowEdit && agentMdOverride.isNotBlank()) {
        "Editing the workspace AGENT.md override is disabled or there is no override."
    }
    return agentMdOverride
}

// 拦截命令文本里直接对项目指令文件的写操作。这不是文件系统隔离。
private val instructionName = Regex("""(?<![\w.-])AGENTS?\.md(?![\w.-])""")

internal fun checkAgentMdCommand(command: String) {
    check(!instructionName.containsMatchIn(command) || WorkspaceCommandPolicy.isReadOnly(command)) {
        "Project AGENT.md and AGENTS.md are read-only. Do not modify them via commands."
    }
}

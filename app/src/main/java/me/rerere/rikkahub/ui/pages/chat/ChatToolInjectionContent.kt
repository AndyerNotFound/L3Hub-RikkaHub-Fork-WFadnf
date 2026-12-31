package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.supportsBuiltInSearch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ChatRequestPreview
import me.rerere.rikkahub.data.ai.ChatRequestPreviewTool
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.toolNames
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.ui.pages.assistant.detail.rememberLocalToolToggleGuard
import me.rerere.rikkahub.ui.style.HorizontalDivider
import me.rerere.rikkahub.ui.style.OutlinedCard
import me.rerere.rikkahub.ui.style.Switch
import org.koin.compose.koinInject

/** 不从工具名反推来源：不同 MCP 实例的服务名甚至完整工具名都可能相同。 */
internal fun groupInjectionTools(
    preview: ChatRequestPreview?,
    localOptions: List<LocalToolOption>,
): Map<Any?, List<ChatRequestPreviewTool>> {
    val localByName = localOptions.flatMap { option -> option.toolNames().map { it to option } }.toMap()
    return preview?.tools.orEmpty().groupBy { tool ->
        val name = tool.name
        when {
            tool.mcpServerId != null -> tool.mcpServerId
            name in localByName -> localByName.getValue(name)
            name.startsWith("workspace_") -> "workspace"
            name.startsWith("memory_") -> "memory"
            name == "search_web" || name == "scrape_web" -> "web"
            name == "recent_chats" || name.startsWith("conversation_") -> "conversation"
            name == "use_skill" -> "skills"
            else -> null
        }
    }
}

/** 开关按助手的配置粒度排列，工具说明只展示请求预览中真正注册的条目。 */
@Composable
internal fun ChatToolInjectionContent(
    assistant: Assistant,
    model: Model?,
    settings: Settings,
    preview: ChatRequestPreview?,
    editable: Boolean,
    onUpdate: ((Assistant) -> Assistant) -> Unit,
) {
    val guard = rememberLocalToolToggleGuard(onUpdate)
    val localOptions = LocalToolOption.all.filter { it != LocalToolOption.PhoneUse || PhoneUseManager.isSupported }
    val servers = settings.mcpServers
    val groups = remember(preview?.tools, localOptions) { groupInjectionTools(preview, localOptions) }
    ToolGroupTitle(stringResource(R.string.tool_override_group_local))
    localOptions.forEach { option ->
        key(option) {
            val checked = option in assistant.localTools
            val warning = guard.phoneWarning?.takeIf { checked && option == LocalToolOption.PhoneUse }
            ToolCard(
                title = option.displayLabel(),
                tools = groups[option].orEmpty(),
                checked = checked,
                enabled = editable,
                hint = warning?.let { stringResource(it) },
                onCheckedChange = { guard.toggle(option, it) },
            )
        }
    }
    ToolGroupTitle(stringResource(R.string.chat_page_details_tools))
    val builtIns = model?.tools.orEmpty().filterNot {
        it == BuiltInTools.Search && model?.findProvider(settings.providers, checkOverwrite = false)?.supportsBuiltInSearch == false
    }
    ToolCard(
        title = stringResource(R.string.chat_page_details_tool_web_search),
        tools = groups["web"].orEmpty(),
        checked = assistant.enableWebSearch,
        enabled = editable,
        hint = if (BuiltInTools.Search in builtIns) stringResource(R.string.chat_tools_search_scope) else null,
        onCheckedChange = { enabled -> onUpdate { it.copy(enableWebSearch = enabled) } },
    )
    ToolCard(
        title = stringResource(R.string.assistant_page_memory),
        tools = groups["memory"].orEmpty(),
        checked = assistant.enableMemory,
        enabled = editable,
        onCheckedChange = { enabled -> onUpdate { it.copy(enableMemory = enabled) } },
    ) {
        if (assistant.enableMemory) {
            ToolSwitch(
                title = stringResource(R.string.assistant_page_memory_write),
                checked = assistant.enableMemoryWrite,
                enabled = editable,
                onCheckedChange = { enabled -> onUpdate { it.copy(enableMemoryWrite = enabled) } },
            )
        }
    }
    ToolCard(
        title = stringResource(R.string.assistant_page_recent_chats),
        tools = groups["conversation"].orEmpty(),
        checked = assistant.enableRecentChatsReference,
        enabled = editable,
        onCheckedChange = { enabled -> onUpdate { it.copy(enableRecentChatsReference = enabled) } },
    )
    if (builtIns.isNotEmpty()) {
        ToolCard(title = stringResource(R.string.chat_tools_builtin), hint = stringResource(R.string.chat_tools_builtin_scope)) {
            builtIns.forEach { tool ->
                val label = when (tool) {
                    BuiltInTools.Search -> R.string.chat_page_details_tool_builtin_search
                    BuiltInTools.UrlContext -> R.string.chat_page_details_tool_builtin_url
                    BuiltInTools.ImageGeneration -> R.string.chat_page_details_tool_builtin_image
                }
                ToolInfo(stringResource(label))
            }
        }
    }
    val workspaceTools = groups["workspace"].orEmpty()
    if (workspaceTools.isNotEmpty() || assistant.allWorkspaceIds.isNotEmpty()) {
        ToolCard(
            title = stringResource(R.string.tool_override_group_workspace),
            tools = workspaceTools,
            hint = stringResource(R.string.chat_tools_workspace_scope),
        )
    }
    val skillManager = koinInject<SkillManager>()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val skills by produceState<List<SkillMetadata>>(emptyList(), skillManager, lifecycle) {
        // 技能文件可能在别的页面或应用中增删，不能只依赖助手的勾选集合。
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = emptyList()
            value = withContext(Dispatchers.IO) { skillManager.listSkills().distinctBy { it.name } }
        }
    }
    if (skills.isNotEmpty() || groups.containsKey("skills")) {
        ToolCard(title = stringResource(R.string.tool_override_group_skills), tools = groups["skills"].orEmpty()) {
            skills.forEach { skill ->
                key(skill.name) {
                    ToolSwitch(
                        title = skill.name,
                        checked = skill.name in assistant.enabledSkills,
                        enabled = editable,
                        onCheckedChange = { enabled ->
                            onUpdate { current ->
                                val names = current.enabledSkills
                                current.copy(enabledSkills = if (enabled) names + skill.name else names - skill.name)
                            }
                        },
                    )
                }
            }
        }
    }
    if (servers.isNotEmpty()) ToolGroupTitle(stringResource(R.string.tool_override_group_mcp))
    servers.forEach { server ->
        key(server.id) {
            val options = server.commonOptions
            val checked = options.enable && server.id in assistant.mcpServers
            ToolCard(
                title = options.name.ifBlank { stringResource(R.string.tool_override_group_mcp) },
                tools = if (checked) groups[server.id].orEmpty() else emptyList(),
                hint = if (options.enable) null else stringResource(R.string.chat_tools_mcp_disabled),
                checked = checked,
                enabled = editable && options.enable,
                onCheckedChange = { enabled ->
                    onUpdate { current ->
                        val ids = current.mcpServers
                        current.copy(mcpServers = if (enabled) ids + server.id else ids - server.id)
                    }
                },
            )
        }
    }
    // 新增或临时注册的工具没有助手级开关时仍能查阅说明。
    groups[null]?.let { other -> ToolCard(title = stringResource(R.string.chat_tools_other), tools = other) }
}

@Composable
private fun ToolGroupTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ToolCard(
    title: String,
    tools: List<ChatRequestPreviewTool> = emptyList(),
    hint: String? = null,
    checked: Boolean = false,
    enabled: Boolean = false,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        if (onCheckedChange == null) {
            Text(title, Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall)
        } else {
            ToolSwitch(title, checked, enabled, onCheckedChange)
        }
        if (hint != null) ToolInfo(hint)
        content()
        if (tools.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tools.forEachIndexed { index, tool ->
                    key(index, tool.name) {
                        HorizontalDivider()
                        ToolDescriptionRow(tool)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolSwitch(title: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun ToolInfo(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

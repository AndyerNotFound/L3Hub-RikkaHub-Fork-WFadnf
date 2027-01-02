package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.supportsBuiltInSearch
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpToolType
import me.rerere.rikkahub.data.ai.subagent.PATCH_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.SEND_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.mcpToolName
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.buildReturnContentTool
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.files.DocumentReader
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.ToolOutputStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.service.BackgroundShellManager
import java.io.File
import kotlin.uuid.Uuid
import me.rerere.workspace.WorkspaceShellStatus

// 搜索结果的体积由用户设置的结果数决定，且结果列表 UI 与引用跳转都依赖完整的 JSON 结构，不参与截断
// 同步等待拿到的是唯一一份子代理答复，不应被截成预览或替换为附件提示。
private val TOOLS_WITHOUT_OUTPUT_TRUNCATION = setOf("search_web", SEND_SUBAGENT_TOOL_NAME, PATCH_SUBAGENT_TOOL_NAME)

/**
 * 这一次生成要不要挂客户端搜索。
 *
 * 模型上标了内置搜索就不再挂客户端搜索；但提供商根本发不出内置搜索时（账号型走 Messages
 * 协议，模型上那个标记只会让两边都落空），忽略这个标记，照常挂客户端搜索。
 */
internal fun shouldUseExternalWebSearch(
    assistant: Assistant,
    model: Model,
    providers: List<ProviderSetting>,
): Boolean {
    if (!assistant.enableWebSearch) return false
    if (BuiltInTools.Search !in model.tools) return true
    val provider = model.findProvider(providers, checkOverwrite = false)
    return provider?.supportsBuiltInSearch == false
}

class InvalidMcpServerNamesException(val names: List<String>) :
    IllegalStateException("Invalid MCP server names: ${names.joinToString(", ")}")

internal data class ChatToolSet(
    val tools: List<Tool>,
    val workspaceToolNames: Map<String, Set<String>>,
)

/** Creates the complete tool set for one generation run, including approval resumption. */
class ChatToolFactory(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val conversationRepository: ConversationRepository,
    private val localTools: LocalTools,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val toolOutputStore: ToolOutputStore,
    private val documentReader: DocumentReader,
) {
    internal suspend fun createTools(
        settings: Settings,
        assistant: Assistant,
        model: Model,
        workspaceCwds: Map<String, String> = emptyMap(),
        documents: List<UIMessagePart.Document> = emptyList(),
        conversationId: Uuid? = null,
        onReturnContent: ((String) -> Unit)? = null,
    ): ChatToolSet {
        val workspaceTools = createWorkspaceTools(
            workspaceIds = assistant.allWorkspaceIds.map { it.toString() },
            workspaceRepository = workspaceRepository,
            cwds = workspaceCwds,
            conversationId = conversationId,
            executionPermission = assistant.executionPermission,
            backgroundShellManager = backgroundShellManager,
        )
        val tools = buildList {
            if (assistant.enableMemory) {
                addAll(
                    buildMemoryTools(
                        repository = memoryRepository,
                        assistantId = assistant.memoryId,
                        allowWrite = assistant.enableMemoryWrite,
                    )
                )
            }
            if (shouldUseExternalWebSearch(assistant, model, settings.providers)) {
                addAll(createSearchTools(settings))
            }
            addAll(
                localTools.getTools(
                    options = assistant.localTools,
                    conversationId = conversationId,
                )
            )
            // 回传权限来自父子关系，与子代理能否继续派生下级无关。
            if (onReturnContent != null) add(buildReturnContentTool(onReturnContent))
            if (assistant.enableRecentChatsReference) {
                addAll(createConversationTools(conversationRepository, assistant.id))
            }
            // 模型不支持工具时长附件仍然直接附上全文
            if (ModelAbility.TOOL in model.abilities) {
                addAll(createDocumentTools(documents) { documentReader.read(it) })
            }
            addAll(workspaceTools.tools)
            addAll(
                createSkillTools(
                    enabledSkills = assistant.enabledSkills,
                    allSkills = if (assistant.enabledSkills.isEmpty()) emptyList() else skillManager.listSkills(),
                    mcpSkills = mcpManager.getAvailableSkills(assistant),
                    readMcpSkill = mcpManager::readSkill,
                )
            )

            val mcpTools = mcpManager.getAllAvailableTools(assistant)
            val invalidNames = mcpTools
                .map { it.second }
                .distinct()
                .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
            if (invalidNames.isNotEmpty()) {
                throw InvalidMcpServerNamesException(invalidNames)
            }
            mcpTools.forEach { (serverId, serverName, tool) ->
                add(
                    Tool(
                        name = mcpToolName(serverName, tool.name),
                        mcpServerId = serverId,
                        description = tool.description ?: "",
                        parameters = { tool.inputSchema },
                        needsApproval = { tool.needsApproval },
                        resultType = if (tool.type == McpToolType.READ) ToolResultType.READ else ToolResultType.WRITE,
                        execute = { mcpManager.callTool(serverId, tool.name, it.jsonObject) },
                    )
                )
            }
        }
        // /tool_outputs is only mounted in local Rootfs workspaces with Shell available.
        val readers = workspaceTools.outputReaderWorkspaceIds
        val truncated = tools.map { withOutputTruncation(it, readers, conversationId) }
        val overridden = applyToolOverrides(truncated, settings.toolOverrides)
        // 运行期设置（回传 / 限流）盖在覆写之后：它改的是行为，不是定义文本
        val workspaceNames = workspaceTools.namesByWorkspace.values.flatten().toSet()
        val tuned = overridden.map { tool ->
            // 工作区工具已经按自己的工作区设置处理过，这里不再用全局值覆盖
            if (tool.name in workspaceNames) tool else tool.withGlobalRuntime(settings.toolRuntime)
        }
        return ChatToolSet(
            tools = tuned,
            workspaceToolNames = workspaceTools.namesByWorkspace,
        )
    }

    /**
     * 「工具覆写」页的目录：不要求某个助手真的启用了这些工具，按应用当前配置把能生成的工具定义列全。
     * 返回的是定义快照，不含执行入口，也不会连接 MCP 服务器。
     */
    suspend fun createToolCatalog(settings: Settings): List<ToolCatalogEntry> {
        val assistant = settings.assistants.firstOrNull { it.id == settings.assistantId }
            ?: settings.assistants.firstOrNull()
            ?: return emptyList()
        val catalogConversationId = Uuid.random()
        val catalogModel = Model()
        val readyWorkspaces = workspaceRepository.listFlow().first()
            .filter { it.shellStatus == WorkspaceShellStatus.READY.name }
        val availableWorkspaceTools = createWorkspaceTools(
            workspaceIds = readyWorkspaces.map { it.id },
            workspaceRepository = workspaceRepository,
            conversationId = catalogConversationId,
            backgroundShellManager = backgroundShellManager,
        ).tools.associateBy { it.name }
        val workspaceTools = createWorkspaceCatalogTools(workspaceRepository, backgroundShellManager)
            .map { availableWorkspaceTools[it.name] ?: it }

        return buildList {
            localTools.getCatalogTools(conversationId = catalogConversationId)
                .forEach { add(it.toCatalogEntry(ToolCatalogGroup.LOCAL, catalogModel)) }

            buildMemoryTools(
                repository = memoryRepository,
                assistantId = assistant.memoryId,
                allowWrite = true,
            ).forEach { add(it.toCatalogEntry(ToolCatalogGroup.MEMORY, catalogModel)) }

            createSearchTools(settings).forEach {
                add(it.toCatalogEntry(ToolCatalogGroup.SEARCH, catalogModel))
            }

            createConversationTools(
                conversationRepo = conversationRepository,
                assistantId = assistant.id,
            ).forEach { add(it.toCatalogEntry(ToolCatalogGroup.CONVERSATION, catalogModel)) }

            workspaceTools.forEach { add(it.toCatalogEntry(ToolCatalogGroup.WORKSPACE, catalogModel)) }

            add(
                createSkillToolForCatalog(skillManager.listSkills())
                    .toCatalogEntry(ToolCatalogGroup.SKILLS, catalogModel)
            )

            // MCP 的定义来自上次同步到配置里的快照，不再触发连接
            settings.mcpServers
                .filter { it.commonOptions.enable }
                .forEach { server ->
                    val serverName = server.commonOptions.name.ifBlank { "MCP" }
                    server.commonOptions.tools
                        .filter { it.enable && it.name.isNotBlank() }
                        .forEach { tool ->
                            add(
                                ToolCatalogEntry(
                                    name = mcpToolName(server.commonOptions.name, tool.name),
                                    description = tool.description.orEmpty(),
                                    parameters = tool.inputSchema?.let { schema ->
                                        ToolOverrideJson.encodeToJsonElement(InputSchema.serializer(), schema)
                                    },
                                    instructions = "",
                                    group = ToolCatalogGroup.MCP,
                                    groupDetail = serverName,
                                )
                            )
                        }
                }
        }.distinctBy { it.name }
    }

    private fun Tool.toCatalogEntry(
        group: ToolCatalogGroup,
        model: Model,
    ): ToolCatalogEntry {
        val schema = parameters()
        return ToolCatalogEntry(
            name = name,
            description = description,
            parameters = schema?.let { ToolOverrideJson.encodeToJsonElement(InputSchema.serializer(), it) },
            instructions = systemPrompt(model, emptyList()).trim(),
            group = group,
        )
    }

    private fun withOutputTruncation(tool: Tool, workspaceIds: List<String>, conversationId: Uuid?): Tool =
        tool.withManagedOutput(
            store = toolOutputStore,
            conversationId = conversationId,
            truncate = tool.name !in TOOLS_WITHOUT_OUTPUT_TRUNCATION,
        ) { saved, fullText ->
            val reader = workspaceIds.firstNotNullOfOrNull { workspaceId ->
                workspaceRepository.getById(workspaceId)?.takeIf {
                    it.capabilities().rootfs && it.isToolEnabled(WORKSPACE_SHELL_TOOL_NAME)
                }
            }
            if (reader == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val fileName = "${saved.id}.txt"
                val outputDir = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() }
                File(outputDir, fileName).writeText(fullText)
                buildString {
                    appendLine("Full output saved to: /tool_outputs/$fileName")
                    appendLine("Use workspace_shell in workspace ${reader.id} (${reader.name}).")
                    appendLine("Use shell to read: `cat /tool_outputs/$fileName`")
                    append("Use shell to search: `grep \"pattern\" /tool_outputs/$fileName`")
                }
            }
        }
}

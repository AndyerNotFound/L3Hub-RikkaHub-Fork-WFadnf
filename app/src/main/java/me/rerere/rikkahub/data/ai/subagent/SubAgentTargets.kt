package me.rerere.rikkahub.data.ai.subagent

import kotlin.uuid.Uuid
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.isAwaitingToolApproval

/** 解析调用方请求的目标助手：UUID 或精确名称（大小写不敏感）。 */
internal fun resolveAssistantUuid(settings: Settings, raw: String): Uuid {
    runCatching { Uuid.parse(raw.trim()) }.getOrNull()?.let { id ->
        if (settings.getAssistantById(id) != null) return id
    }
    settings.assistants.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }?.let { return it.id }
    throw IllegalArgumentException(
        "assistant_id \"$raw\" is neither a known assistant UUID nor an exact assistant name. " +
            "Available: " + settings.assistants.joinToString { "${it.name}=${it.id}" }
    )
}

internal fun resolveTargetAssistant(settings: Settings, parent: Conversation, assistantIdRaw: String?): Assistant =
    if (assistantIdRaw != null) {
        val uuid = resolveAssistantUuid(settings, assistantIdRaw)
        settings.getAssistantById(uuid)
            ?: throw IllegalArgumentException("Assistant $uuid not found.")
    } else {
        settings.getAssistantById(parent.assistantId) ?: settings.getCurrentAssistant()
    }

/** 工具说明、review 和实际选模使用同一份有序候选。空白名单表示不限制。 */
internal fun Settings.subAgentModels(): List<Model> {
    val available = providers.asSequence().filter { it.enabled }.flatMap { it.models }
        .filter { it.type == ModelType.CHAT }.associateBy { it.id }
    return if (subAgentModelIds.isEmpty()) available.values.toList()
    else subAgentModelIds.mapNotNull(available::get)
}

/** 先限制候选再匹配，避免不同提供商的同名模型绕过白名单或选错账号。 */
internal fun Settings.resolveRequestedSubAgentModel(raw: String): Model {
    val key = raw.trim()
    val allowed = subAgentModels()
    val uuid = runCatching { Uuid.parse(key) }.getOrNull()
    if (uuid != null) allowed.firstOrNull { it.id == uuid }?.let { return it }
    val matches = allowed.filter {
        it.modelId.equals(key, ignoreCase = true) || it.displayName.equals(key, ignoreCase = true)
    }
    require(matches.isNotEmpty()) { "Unknown or disallowed model: $key. Use a model listed in send_subagent." }
    require(matches.size == 1) { "Ambiguous model: $key. Use the UUID from send_subagent." }
    return matches.single()
}

/** 新建且未指定时按助手 → 父会话 → 全局 → 首个可用候选（优先白名单顺序）选取。 */
internal fun resolveSubAgentModel(
    settings: Settings,
    assistant: Assistant,
    parent: Conversation,
    modelIdRaw: String?,
): Model {
    if (modelIdRaw != null) return settings.resolveRequestedSubAgentModel(modelIdRaw)
    val allowed = settings.subAgentModels()
    val candidates = listOfNotNull(
        settings.findModelById(assistant.chatModelId),
        settings.getChatModelOf(parent),
        settings.findModelById(settings.chatModelId),
    )
    return candidates.firstOrNull { candidate -> allowed.any { it.id == candidate.id } }
        ?: allowed.firstOrNull()
        ?: throw IllegalArgumentException(
            "No usable sub-agent model. Configure sub-agent models in Settings → Model."
        )
}

/** 出队才切换，只改子会话自己的模型和随模型变化的内置搜索，不改助手默认值。 */
internal fun Conversation.withSubAgentModel(settings: Settings, modelId: Uuid): Conversation {
    require(parentConversationId != null) { "Cannot switch a main conversation via send_subagent." }
    val model = settings.subAgentModels().firstOrNull { it.id == modelId }
        ?: throw IllegalArgumentException("Sub-agent model $modelId is no longer available or allowed.")
    val bound = bindConfig(settings)
    val current = checkNotNull(bound.config)
    if (current.chatModelId == model.id) return bound
    return bound.copy(config = current.copy(
        chatModelId = model.id,
        builtInSearch = current.enableWebSearch && BuiltInTools.Search in model.tools,
    ))
}

internal fun requireSubAgentEnabledOnCaller(settings: Settings, caller: Conversation) {
    val assistant = settings.getAssistantOf(caller)
    require(LocalToolOption.SubAgent in assistant.localTools) {
        "The sub-agent local tool is not enabled for this assistant. Enable \"Sub-agents\" in Assistant settings."
    }
}

/**
 * 权限与归属边界：只有 `target` 的 `parentConversationId` 祖先链上能走到 `caller.id`（且 `caller != target`），
 * 才允许对 target 做 send/stop/patch/review。这样模型拿不到任意用户会话的 id 去乱改，也不能对自己下刀。
 */
internal suspend fun requireSubAgentInCallerTree(
    caller: Conversation,
    childId: Uuid,
    child: Conversation,
    loadParentLinks: suspend (List<String>) -> Map<String, String>,
) {
    require(caller.id != childId) {
        "Cannot target your own conversation with a sub-agent tool. Omit conversation_id to spawn a new sub-agent, or target a child's conversation_id."
    }
    var cursor = child.parentConversationId?.toString()
    var hops = 0
    while (cursor != null && hops < 16) {
        if (cursor == caller.id.toString()) return
        hops++
        val links = loadParentLinks(listOf(cursor))
        val parentRaw = links[cursor].orEmpty()
        if (parentRaw.isBlank()) break
        cursor = parentRaw
    }
    throw IllegalArgumentException(
        "Conversation $childId is not a sub-agent in your delegation tree (your conversation is ${caller.id}). " +
            "Only operate on sub-agents you spawned. Call review_subagent() with no arguments to list your children."
    )
}

/** 计算会话沿 parent 链的深度：主会话为 0，第一层子代理为 1，以此类推。 */
internal suspend fun computeConversationDepth(
    id: Uuid,
    loadParentLinks: suspend (List<String>) -> Map<String, String>,
): Int {
    var depth = 0
    var current = id.toString()
    val visited = HashSet<String>()
    repeat(MAX_SUB_AGENT_DEPTH + 8) {
        if (!visited.add(current)) return depth
        val parent = loadParentLinks(listOf(current))[current].orEmpty()
        if (parent.isBlank()) return depth
        depth++
        current = parent
    }
    return depth
}

/** 会话是否有落到磁盘/内存且子代理工具已开启的判定辅助（未加载会话回退读库） */
internal fun storedConversationStatusOrFallback(
    stored: Conversation?,
    fallbackState: String,
    fallbackHasMessages: Boolean,
): String = effectiveSubAgentStatus(
    storedState = stored?.subAgentState ?: fallbackState,
    hasActiveJob = false,
    isAwaitingApproval = stored?.isAwaitingToolApproval == true,
    hasQueuedMessages = false,
    inboxPaused = (stored?.subAgentState ?: fallbackState) == SUB_AGENT_STATE_STOPPED,
    hasMessages = stored?.currentMessages?.isNotEmpty() ?: fallbackHasMessages,
)

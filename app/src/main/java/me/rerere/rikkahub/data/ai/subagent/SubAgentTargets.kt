package me.rerere.rikkahub.data.ai.subagent

import kotlin.uuid.Uuid
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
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

/**
 * 解析子代理使用的模型。
 *
 * - 显式传 [modelIdRaw]：必须在 `subAgentModelIds` 白名单内（白名单为空表示不限制）；
 * - 不传：按「助手默认模型 → 父会话模型 → 全局默认模型 → 白名单第一个」的顺序挑第一个允许的模型。
 */
internal fun resolveSubAgentModel(
    settings: Settings,
    assistant: Assistant,
    parent: Conversation,
    modelIdRaw: String?,
    allowList: List<Uuid>,
): Model {
    if (modelIdRaw != null) {
        val model = runCatching { Uuid.parse(modelIdRaw.trim()) }.getOrNull()
            ?.let { settings.findModelById(it) }
            ?: settings.providers.flatMap { it.models }.firstOrNull {
                it.modelId.equals(modelIdRaw.trim(), ignoreCase = true) ||
                    it.displayName.equals(modelIdRaw.trim(), ignoreCase = true)
            }
        requireNotNull(model) { "model_id \"$modelIdRaw\" was not found in configured models." }
        require(allowList.isEmpty() || model.id in allowList) {
            "Model \"${model.displayName.ifBlank { model.modelId }}\" is not in the allowed sub-agent model list. " +
                "Add it in Settings → Model → Sub-agent model configuration, or omit model_id to use an allowed model."
        }
        return model
    }

    val candidates = listOfNotNull(
        assistant.chatModelId?.let { settings.findModelById(it) },
        settings.getChatModelOf(parent),
        settings.findModelById(settings.chatModelId),
    )
    candidates.firstOrNull { allowList.isEmpty() || it.id in allowList }?.let { return it }
    if (allowList.isNotEmpty()) {
        val fromAllow = settings.findModelById(allowList.first())
        if (fromAllow != null) return fromAllow
    }
    throw IllegalArgumentException(
        "No usable sub-agent model resolved. Configure sub-agent models in Settings → Model → Sub-agent model configuration."
    )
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

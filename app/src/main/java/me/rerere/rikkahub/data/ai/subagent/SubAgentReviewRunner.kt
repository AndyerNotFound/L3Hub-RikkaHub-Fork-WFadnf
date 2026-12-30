package me.rerere.rikkahub.data.ai.subagent

import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.db.dao.SubAgentSummaryRow
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository

/**
 * `review_subagent` 的执行器：按搜索回读子代理记录、按位置精读、读取最近条目或列出全部子代理。
 * 纯读路径，不修改会话状态。
 */
internal class SubAgentReviewRunner(
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
) {
    suspend fun execute(
        callerId: Uuid,
        request: ReviewSubAgentRequest,
        statusResolver: suspend (Conversation, SubAgentSummaryRow?) -> String,
        authorizeTarget: suspend (caller: Conversation, childId: Uuid, target: Conversation) -> Unit,
        loadConversationSnapshot: suspend (Uuid) -> Conversation?,
        conversationDepth: suspend (Uuid) -> Int,
        findLoadedConversation: (Uuid) -> Conversation? = { null },
    ): JsonObject = withContext(Dispatchers.IO) {
        val settings = settingsStore.awaitLoaded()
        if (request.conversationId == null && request.query.isNullOrBlank() && request.positions.isEmpty()) {
            return@withContext overview(callerId, settings, conversationDepth, statusResolver, findLoadedConversation)
        }
        val rawId = request.conversationId
        require(!rawId.isNullOrBlank()) {
            "conversation_id is required when query or positions is specified."
        }
        val childId = parseUuidOrThrow(rawId, "conversation_id")
        val caller = loadConversationSnapshot(callerId)
            ?: throw IllegalArgumentException("Caller conversation $callerId not found.")
        val target = loadConversationSnapshot(childId)
            ?: throw IllegalArgumentException("Sub-agent conversation $childId not found.")
        authorizeTarget(caller, childId, target)

        val transcript = buildSubAgentTranscript(target.messageNodes)
        val status = statusResolver(target, null)
        val assistantName = settings.getAssistantById(target.assistantId)?.name.orEmpty().ifBlank { target.id.toString() }

        val base = linkedMapOf<String, JsonElement>(
            "conversation_id" to JsonPrimitive(childId.toString()),
            "title" to JsonPrimitive(target.title.ifBlank { "Untitled" }),
            "assistant" to JsonPrimitive(assistantName),
            "state" to JsonPrimitive(status),
            "rounds" to JsonPrimitive(target.currentMessages.count { it.role.name == "USER" && !it.isContextCheckpoint }),
            "total_entries" to JsonPrimitive(transcript.size),
        )

        if (request.positions.isNotEmpty()) {
            val (items, missing) = buildPositionReview(transcript, request.positions, request.context)
            return@withContext JsonObject(
                base + mapOf(
                    "mode" to JsonPrimitive("positions"),
                    "messages" to JsonArray(items),
                    "missing_positions" to JsonArray(missing.map { JsonPrimitive(it) }),
                )
            )
        }

        if (!request.query.isNullOrBlank()) {
            val query = request.query
            val ftsHits = runCatching {
                conversationRepo.searchMessagesOfConversation(query, childId, limit = 60)
            }.getOrDefault(emptyList()).map { it.messageId to it.snippet }
            val hits = mergeSearchHits(
                entries = transcript,
                ftsHits = ftsHits,
                query = query,
                role = request.role,
                limit = request.limit,
            )
            val byPos = transcript.associateBy { it.position }
            return@withContext JsonObject(
                base + mapOf(
                    "mode" to JsonPrimitive("search"),
                    "query" to JsonPrimitive(query),
                    "match_count" to JsonPrimitive(hits.size),
                    "results" to buildJsonArray { hits.forEach { add(it.toReviewJson(byPos, request.context)) } },
                    "hint" to JsonPrimitive(
                        "Pass positions=[<position>] with context=1..3 to read full messages around a hit."
                    ),
                )
            )
        }

        val filtered = if (request.role == null) transcript else transcript.filter { it.role == request.role }
        val recent = filtered.takeLast(request.limit)
        JsonObject(
            base + mapOf(
                "mode" to JsonPrimitive("recent"),
                "messages" to buildJsonArray { recent.forEach { add(it.toFullEntryJson()) } },
            )
        )
    }

    private suspend fun overview(
        callerId: Uuid,
        settings: Settings,
        conversationDepth: suspend (Uuid) -> Int,
        statusResolver: suspend (Conversation, SubAgentSummaryRow?) -> String,
        findLoadedConversation: (Uuid) -> Conversation?,
    ): JsonObject {
        val children = conversationRepo.getChildSubAgentSummaries(callerId)
        val allowedModels = settings.subAgentModelIds.mapNotNull { settings.findModelById(it) }
        return buildJsonObject {
            put("caller_conversation_id", callerId.toString())
            put("caller_depth", conversationDepth(callerId))
            put("max_depth", MAX_SUB_AGENT_DEPTH)
            put("children_count", children.size)
            put("children", buildJsonArray {
                children.forEach { row ->
                    val rowUuid = runCatching { Uuid.parse(row.id) }.getOrNull()
                    val loaded = rowUuid?.let(findLoadedConversation)
                    val status = if (loaded != null) {
                        statusResolver(loaded, row)
                    } else if (rowUuid != null) {
                        val stored = conversationRepo.getConversationById(rowUuid)
                        statusResolver(
                            stored ?: Conversation(
                                id = rowUuid,
                                assistantId = runCatching { Uuid.parse(row.assistantId) }.getOrNull() ?: callerId,
                                title = row.title,
                                messageNodes = emptyList(),
                                subAgentTask = row.subAgentTask,
                                subAgentState = row.subAgentState,
                            ),
                            row,
                        )
                    } else {
                        row.subAgentState
                    }
                    add(
                        buildJsonObject {
                            put("conversation_id", row.id)
                            put("title", row.title.ifBlank { "Untitled" })
                            put("assistant_id", row.assistantId)
                            put(
                                "assistant_name",
                                runCatching { Uuid.parse(row.assistantId) }.getOrNull()
                                    ?.let { settings.getAssistantById(it)?.name }.orEmpty(),
                            )
                            put("state", status)
                            put("task", row.subAgentTask)
                            put("preview", row.preview.take(200))
                            put("updated_at", row.updateAt)
                        }
                    )
                }
            })
            put("allowed_models", buildJsonArray {
                allowedModels.forEach { model ->
                    add(
                        buildJsonObject {
                            put("model_id", model.id.toString())
                            put("name", model.displayName.ifBlank { model.modelId })
                        }
                    )
                }
            })
        }
    }
}

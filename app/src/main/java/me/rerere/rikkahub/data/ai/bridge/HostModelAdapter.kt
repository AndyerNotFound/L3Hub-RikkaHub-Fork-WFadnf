package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** Providers retain authentication, quota and billing. LLL owns the retry budget. */
internal class HostModelAdapter(
    private val settingsStore: SettingsStore,
    private val conversations: ConversationRepository,
    private val requests: ChatRequestFactory,
    private val providers: ProviderManager,
    private val usage: UsageRecorder,
    private val chat: () -> me.rerere.rikkahub.service.ChatService,
) {
    private val replay = ConcurrentHashMap<String, UIMessage>()

    /**
     * Answer a sub-agent request.
     *
     * The frame's `model` field carries the child conversation id: a sub-agent's route
     * name *is* its id, so the host can find the delegation snapshot the round was
     * admitted under and re-check it on every step.
     */
    suspend fun answer(frame: JsonObject): JsonObject {
        val id = frame.getValue("id").jsonPrimitive.content
        return try {
            val childId = Uuid.parse(frame.getValue("model").jsonPrimitive.content)
            val conversation = conversations.getConversationById(childId) ?: error("Sub-agent conversation was deleted")
            val delegation = conversation.config?.bridgeDelegation ?: error("Unregistered sub-agent model route")
            complete(id, childId, conversation, delegation.capabilitySnapshot, delegation.allowedTools, frame)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure(id, e)
        }
    }

    /**
     * Answer a request for the root conversation.
     *
     * The root has no delegation snapshot: its own assistant profile is the ceiling and
     * every tool its turn context exposes is permitted. The conversation comes from the
     * session rather than the frame, because a root frame carries a route name in
     * `model`, not an id.
     *
     * Known limitation, and the reason this path is not the cutover: the write-back below
     * stores the decoded bridge messages, which flatten every non-text part. A root turn
     * that carried an image, a reasoning block or a citation would lose them. TRANS/06
     * replaces this with the reference replay the sub-agent path already uses for model
     * output. Until then a root turn is a zero-tool, text-only verification path.
     */
    suspend fun answerRoot(conversationId: Uuid, frame: JsonObject): JsonObject {
        val id = frame.getValue("id").jsonPrimitive.content
        return try {
            val conversation = conversations.getConversationById(conversationId)
                ?: error("Root conversation was deleted")
            complete(id, conversationId, conversation, capabilityLimit = null, allowedTools = null, frame)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure(id, e)
        }
    }

    /**
     * The one path a completion takes, whatever admitted it.
     *
     * `capabilityLimit` narrows the assistant profile (a child), `allowedTools` narrows
     * the tool list (a child); both null means the conversation's own profile applies
     * unchanged (the root).
     */
    private suspend fun complete(
        id: String,
        conversationId: Uuid,
        conversation: Conversation,
        capabilityLimit: Assistant?,
        allowedTools: Set<String>?,
        frame: JsonObject,
    ): JsonObject {
        val turn = requests.createContext(settingsStore.awaitLoaded(), conversation, capabilityLimit)
        val messages = BridgeJson.decodeFromJsonElement(ListSerializer(BridgeMessage.serializer()), frame.getValue("messages"))
        val schemas = frame.getValue("tools").jsonArray
        val permitted = turn.tools
            .filter { allowedTools == null || it.name in allowedTools }
            .associateBy { it.name }
        val tools = schemas.map { raw -> permitted.authorized(raw) }
        // TRANS/04 replaces this with the full `buildStep`: a sub-agent may skip the input
        // transformers because its parent already ran them, a root turn may not.
        val (_, params) = requests.bridgeStep(turn, emptyList())
        val decoded = BridgeMessages.decode(messages, conversation.currentMessages) { replay[it] }
        val modelMessages = projectToolResultsForModel(
            messages = decoded,
            tools = tools,
            includeDetails = turn.providerSetting.guard.toolCallDetailsEnabled,
        )
        chat().updateBridgeConversation(conversationId) { it.updateCurrentMessages(decoded.filter { m -> m.role != me.rerere.ai.core.MessageRole.SYSTEM }) }
        val result = usage.wrap(
            providers.getProviderByType(turn.providerSetting),
            UsageTag(UsageSource.CHAT, turn.assistant.id, conversation.id),
        ).generateText(
            providerSetting = turn.providerSetting,
            messages = modelMessages,
            params = params.copy(tools = tools, sessionId = conversation.id.toString()),
        )
        val reference = result.message.id.toString()
        replay[reference] = result.message
        chat().updateBridgeConversation(conversationId) {
            it.updateCurrentMessages(decoded.filter { m -> m.role != me.rerere.ai.core.MessageRole.SYSTEM } + result.message)
        }
        return buildJsonObject {
            put("type", "model_reply"); put("id", id)
            put("message", BridgeJson.encodeToJsonElement(BridgeMessage.serializer(), BridgeMessages.encode(result.message, reference)))
            put("model", result.model)
            put("usage", buildJsonObject {
                put("prompt_tokens", result.usage?.promptTokens ?: 0)
                put("completion_tokens", result.usage?.completionTokens ?: 0)
                put("cached_tokens", result.usage?.cachedTokens ?: 0)
            })
        }
    }

    /** A schema the model asked for must already be one this turn may offer. */
    private fun Map<String, Tool>.authorized(raw: kotlinx.serialization.json.JsonElement): Tool {
        val function = raw.jsonObject.getValue("function").jsonObject
        val name = function.getValue("name").jsonPrimitive.content
        return this[name] ?: error("Model requested an unauthorized tool schema")
    }

    /**
     * Do not send provider exception messages: they may contain URLs or headers.
     */
    private fun failure(id: String, cause: Exception): JsonObject = buildJsonObject {
        put("type", "model_reply"); put("id", id)
        put("error", buildJsonObject {
            put("kind", "fatal")
            put("detail", "Host model request failed (${cause::class.simpleName})")
        })
    }

    fun close() { replay.clear() }
}

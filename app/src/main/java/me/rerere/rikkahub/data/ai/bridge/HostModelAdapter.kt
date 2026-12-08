package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.datastore.SettingsStore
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

    suspend fun answer(frame: JsonObject): JsonObject {
        val id = frame.getValue("id").jsonPrimitive.content
        return try {
            val childId = Uuid.parse(frame.getValue("model").jsonPrimitive.content)
            val conversation = conversations.getConversationById(childId) ?: error("Sub-agent conversation was deleted")
            val delegation = conversation.config?.bridgeDelegation ?: error("Unregistered sub-agent model route")
            val turn = requests.createContext(settingsStore.awaitLoaded(), conversation, delegation.capabilitySnapshot)
            val messages = BridgeJson.decodeFromJsonElement(ListSerializer(BridgeMessage.serializer()), frame.getValue("messages"))
            val schemas = frame.getValue("tools").jsonArray
            val permitted = turn.tools.filter { it.name in delegation.allowedTools }.associateBy { it.name }
            val tools = schemas.map { raw ->
                val function = raw.jsonObject.getValue("function").jsonObject
                val name = function.getValue("name").jsonPrimitive.content
                val definition = permitted[name] ?: error("Model requested an unauthorized tool schema")
                definition
            }
            val (_, params) = requests.bridgeStep(turn, emptyList())
            val decoded = BridgeMessages.decode(messages, conversation.currentMessages) { replay[it] }
            val modelMessages = projectToolResultsForModel(
                messages = decoded,
                tools = tools,
                includeDetails = turn.providerSetting.guard.toolCallDetailsEnabled,
            )
            chat().updateBridgeConversation(childId) { it.updateCurrentMessages(decoded.filter { m -> m.role != me.rerere.ai.core.MessageRole.SYSTEM }) }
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
            chat().updateBridgeConversation(childId) {
                it.updateCurrentMessages(decoded.filter { m -> m.role != me.rerere.ai.core.MessageRole.SYSTEM } + result.message)
            }
            buildJsonObject {
                put("type", "model_reply"); put("id", id)
                put("message", BridgeJson.encodeToJsonElement(BridgeMessage.serializer(), BridgeMessages.encode(result.message, reference)))
                put("model", result.model)
                put("usage", buildJsonObject {
                    put("prompt_tokens", result.usage?.promptTokens ?: 0)
                    put("completion_tokens", result.usage?.completionTokens ?: 0)
                    put("cached_tokens", result.usage?.cachedTokens ?: 0)
                })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Do not send provider exception messages: they may contain URLs or headers.
            buildJsonObject {
                put("type", "model_reply"); put("id", id)
                put("error", buildJsonObject { put("kind", "fatal"); put("detail", "Host model request failed (${e::class.simpleName})") })
            }
        }
    }

    fun close() { replay.clear() }
}

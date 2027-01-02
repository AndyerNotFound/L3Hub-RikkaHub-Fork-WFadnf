package me.rerere.rikkahub.data.datastore.migration

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.data.datastore.DEFAULT_AUTO_MODEL_ID

/** Exact legacy identities, never provider names, URLs, arbitrary paths or model extensions. */
internal object RetiredFeatureSettings {
    const val CLEANUP_KEY = "_retiredFeatureCleanup"
    private val localTypes = setOf("litert", "gguf", "onnx")
    private val displayKeys = setOf(
        "settingsCardLayout",
        "showTopBarBackground", "enableTopBarBlur", "topBarBlurRadius", "topBarSurfaceOpacity",
        "inputBlurRadius", "inputSurfaceOpacity", "chatMessageBackgroundStyle",
        "userChatBubbleStyleOverrides", "assistantChatBubbleStyleOverrides",
        "thinkingToolCardStyleOverrides", "customizeThinkingToolCards",
    )
    private val globalModels = setOf(
        "chatModelId", "fastModelId", "translateModeId", "imageGenerationModelId", "ocrModelId",
    )

    data class Cleanup(val backgrounds: Set<String> = emptySet(), val models: Set<String> = emptySet()) {
        operator fun plus(other: Cleanup) = Cleanup(backgrounds + other.backgrounds, models + other.models)
        val isEmpty: Boolean get() = backgrounds.isEmpty() && models.isEmpty()

        fun toJson(): JsonObject = JsonObject(mapOf(
            "backgrounds" to JsonArray(backgrounds.sorted().map(::JsonPrimitive)),
            "models" to JsonArray(models.sorted().map(::JsonPrimitive)),
        ))
    }

    data class Result(val settings: JsonObject, val cleanup: Cleanup)

    fun cleanupOf(root: JsonObject): Cleanup {
        val recorded = root[CLEANUP_KEY] as? JsonObject
        val background = ((root["advancedAppearanceSetting"] as? JsonObject)?.get("globalBackground")).text()
        return Cleanup(
            backgrounds = recorded?.get("backgrounds").strings() + listOfNotNull(background?.takeIf { it.isNotBlank() }),
            models = recorded?.get("models").strings(),
        )
    }

    fun clean(root: JsonObject): Result {
        val fields = root.toMutableMap()
        var cleanup = cleanupOf(root)
        fields.remove("advancedAppearanceSetting")
        fields.remove(CLEANUP_KEY)
        (fields["displaySetting"] as? JsonObject)?.let { display ->
            fields["displaySetting"] = JsonObject(display - displayKeys)
        }
        // 备份整份解码，只跳过已移除的媒体类型，不影响同名聊天配置。
        (fields["mediaGenerationProviders"] as? JsonArray)?.let { providers ->
            fields["mediaGenerationProviders"] = JsonArray(providers.filterNot {
                (it as? JsonObject)?.get("type").text() == "apimart"
            })
        }
        val removedModels = cleanup.models.toMutableSet()
        val removedProviders = mutableSetOf<String>()
        fun collect(provider: JsonObject) {
            provider["id"].text()?.let(removedProviders::add)
            (provider["models"] as? JsonArray).orEmpty().forEach { model ->
                ((model as? JsonObject)?.get("id")).text()?.let(removedModels::add)
            }
        }
        fun cleanProvider(element: JsonElement): JsonElement? {
            val provider = element as? JsonObject ?: return element
            if (provider["type"].text() in localTypes) {
                collect(provider)
                return null
            }
            val models = provider["models"] as? JsonArray ?: return element
            val kept = models.mapNotNull { model ->
                val obj = model as? JsonObject ?: return@mapNotNull model
                val override = obj["providerOverwrite"] as? JsonObject ?: return@mapNotNull model
                val cleaned = cleanProvider(override)
                if (cleaned == null) {
                    // Removing only the override would silently send a formerly local model to the network.
                    obj["id"].text()?.let(removedModels::add)
                    null
                } else JsonObject(obj + ("providerOverwrite" to cleaned))
            }
            return JsonObject(provider + ("models" to JsonArray(kept)))
        }
        (fields["providers"] as? JsonArray)?.let { providers ->
            fields["providers"] = JsonArray(providers.mapNotNull(::cleanProvider))
        }
        // An id shared with a surviving model is still live; never clear its references.
        fun modelIds(provider: JsonElement): Set<String> {
            val obj = provider as? JsonObject ?: return emptySet()
            return (obj["models"] as? JsonArray).orEmpty().flatMap { model ->
                val m = model as? JsonObject ?: return@flatMap emptyList<String>()
                listOfNotNull(m["id"].text()) + (m["providerOverwrite"]?.let(::modelIds).orEmpty())
            }.toSet()
        }
        val providers = fields["providers"] as? JsonArray
        removedModels.removeAll(providers.orEmpty().flatMap(::modelIds).toSet())
        val liveProviderIds = providers.orEmpty().mapNotNull { (it as? JsonObject)?.get("id").text() }.toSet()
        removedProviders.removeAll(liveProviderIds)
        (fields["providerGroupAssignments"] as? JsonObject)?.let {
            fields["providerGroupAssignments"] = JsonObject(it - removedProviders)
        }
        (fields["deletedBuiltInProviderIds"] as? JsonArray)?.let {
            fields["deletedBuiltInProviderIds"] = JsonArray(it.filterNot { id -> id.text() in removedProviders })
        }
        (fields["favoriteModels"] as? JsonArray)?.let {
            fields["favoriteModels"] = JsonArray(it.filterNot { id -> id.text() in removedModels })
        }
        globalModels.forEach { key ->
            if (fields[key].text() in removedModels) fields[key] = JsonPrimitive(DEFAULT_AUTO_MODEL_ID.toString())
        }
        if (fields["memoryModelId"].text() in removedModels) fields["memoryModelId"] = JsonNull
        (fields["assistants"] as? JsonArray)?.let { assistants ->
            fields["assistants"] = JsonArray(assistants.map { element ->
                val assistant = element as? JsonObject ?: return@map element
                val values = assistant.toMutableMap()
                listOf("chatModelId", "dreamingModelId").forEach { key ->
                    if (values[key].text() in removedModels) values[key] = JsonNull
                }
                (values["heartbeat"] as? JsonObject)?.let { heartbeat ->
                    if (heartbeat["modelId"].text() in removedModels) {
                        values["heartbeat"] = JsonObject(heartbeat + ("modelId" to JsonNull))
                    }
                }
                JsonObject(values)
            })
        }
        // Model-level OCR references can also point at a removed local model.
        fun cleanOcr(element: JsonElement): JsonElement {
            val provider = element as? JsonObject ?: return element
            val models = provider["models"] as? JsonArray ?: return element
            return JsonObject(provider + ("models" to JsonArray(models.map { model ->
                val obj = model as? JsonObject ?: return@map model
                val values = obj.toMutableMap()
                if (values["ocrModelId"].text() in removedModels) values["ocrModelId"] = JsonNull
                values["providerOverwrite"]?.let { values["providerOverwrite"] = cleanOcr(it) }
                JsonObject(values)
            })))
        }
        providers?.let { fields["providers"] = JsonArray(it.map(::cleanOcr)) }
        cleanup = cleanup.copy(models = removedModels)
        return Result(JsonObject(fields), cleanup)
    }

    fun cleanConversationConfig(raw: String, removedModels: Set<String>): String {
        val fields = runCatching {
            me.rerere.rikkahub.utils.JsonInstant.parseToJsonElement(raw) as? JsonObject
        }.getOrNull() ?: return raw
        if (fields["chatModelId"].text() !in removedModels) return raw
        return me.rerere.rikkahub.utils.JsonInstant.encodeToString(JsonObject(fields + ("chatModelId" to JsonNull)))
    }

    /** Staging-only metadata survives a process restart; ordinary Settings exports never include it. */
    fun forRestore(result: Result): JsonObject = if (result.cleanup.isEmpty) result.settings else
        JsonObject(result.settings + (CLEANUP_KEY to result.cleanup.toJson()))

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.strings(): Set<String> = (this as? JsonArray).orEmpty().mapNotNull { it.text() }.toSet()
}

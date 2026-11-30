package me.rerere.rikkahub.data.datastore.migration

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/** 在反序列化 Settings 之前，清理退役的本地推理提供商及其可确认的设置引用。 */
internal object RetiredLocalProviderCleanup {

    private val RETIRED_TYPES = listOf("litert", "gguf", "onnx")
    private val AUTO_MODEL_FIELDS = listOf("chatModelId", "fastModelId", "translateModeId")
    private val RESET_MODEL_FIELDS = listOf(
        "memoryModelId", "modelFingerprintModelId", "imageGenerationModelId", "ocrModelId",
    )

    fun mightContainRetiredType(raw: String?): Boolean {
        if (raw == null) return false
        // 有转义时交给 JSON 解析，兼容以 Unicode 转义保存的类型名。
        if (raw.contains('\\')) return true
        return RETIRED_TYPES.any { raw.contains("\"$it\"") }
    }

    fun containsRetiredProvider(providers: JsonArray?): Boolean =
        providers?.any { hasRetiredType(it) } ?: false

    private fun hasRetiredType(provider: JsonElement): Boolean {
        if (isRetiredProvider(provider)) return true
        return modelsOf(provider).any { model ->
            field(model, "providerOverwrite")?.let { hasRetiredType(it) } ?: false
        }
    }

    /** 历史会话的模型快照继续走现有的失效模型回退。 */
    fun pruneSettings(root: MutableMap<String, JsonElement>, autoModelId: String) {
        val providers = root["providers"] as? JsonArray ?: return
        if (!containsRetiredProvider(providers)) return

        val keptProviders = ArrayList<JsonElement>()
        val removedProviderIds = HashSet<String>()
        val removedModelIds = HashSet<String>()
        for (provider in providers) {
            if (isRetiredProvider(provider)) {
                addId(removedProviderIds, provider)
                for (model in modelsOf(provider)) addId(removedModelIds, model)
            } else {
                keptProviders.add(provider)
            }
        }
        // 保留的提供商或模型仍拥有同一 ID 时，继续保留引用。
        for (provider in keptProviders) {
            removedProviderIds.remove(entryId(provider))
            for (model in modelsOf(provider)) removedModelIds.remove(entryId(model))
        }
        root["providers"] = JsonArray(keptProviders.map { pruneModelLinks(it, removedModelIds) })
        pruneGroupAssignments(root, removedProviderIds)
        if (removedModelIds.isNotEmpty()) {
            pruneModelSelections(root, removedModelIds, autoModelId)
        }
    }

    private fun pruneGroupAssignments(root: MutableMap<String, JsonElement>, removedProviderIds: Set<String>) {
        if (removedProviderIds.isEmpty()) return
        val groups = root["providerGroupAssignments"] as? JsonObject ?: return
        val cleaned = LinkedHashMap(groups)
        val removed = cleaned.keys.removeAll { it.lowercase(Locale.ROOT) in removedProviderIds }
        if (removed) root["providerGroupAssignments"] = JsonObject(cleaned)
    }

    private fun pruneModelSelections(
        root: MutableMap<String, JsonElement>,
        removedModelIds: Set<String>,
        autoModelId: String,
    ) {
        (root["favoriteModels"] as? JsonArray)?.let { favorites ->
            val cleaned = ArrayList(favorites)
            if (cleaned.removeAll { idOf(it) in removedModelIds }) {
                root["favoriteModels"] = JsonArray(cleaned)
            }
        }
        for (field in AUTO_MODEL_FIELDS) {
            if (idOf(root[field]) in removedModelIds) {
                root[field] = JsonPrimitive(autoModelId)
            }
        }
        for (field in RESET_MODEL_FIELDS) removeModelReference(root, field, removedModelIds)
        (root["assistants"] as? JsonArray)?.let { assistants ->
            val cleaned = assistants.map { pruneAssistantLinks(it, removedModelIds) }
            if (cleaned != assistants) root["assistants"] = JsonArray(cleaned)
        }
    }

    private fun pruneAssistantLinks(assistant: JsonElement, removedModelIds: Set<String>): JsonElement {
        val fields = assistant as? JsonObject ?: return assistant
        val cleaned = LinkedHashMap(fields)
        removeModelReference(cleaned, "chatModelId", removedModelIds)
        removeModelReference(cleaned, "dreamingModelId", removedModelIds)
        val heartbeat = fields["heartbeat"] as? JsonObject
        if (heartbeat != null && idOf(heartbeat["modelId"]) in removedModelIds) {
            val cleanedHeartbeat = LinkedHashMap(heartbeat)
            cleanedHeartbeat.remove("modelId")
            cleaned["heartbeat"] = JsonObject(cleanedHeartbeat)
        }
        return if (cleaned == fields) assistant else JsonObject(cleaned)
    }

    private fun pruneModelLinks(provider: JsonElement, removedModelIds: Set<String>): JsonElement {
        val fields = provider as? JsonObject ?: return provider
        val models = fields["models"] as? JsonArray ?: return provider

        val cleanedModels = models.map { model ->
            val modelFields = model as? JsonObject ?: return@map model
            val cleaned = LinkedHashMap(modelFields)
            removeModelReference(cleaned, "ocrModelId", removedModelIds)
            val override = modelFields["providerOverwrite"]
            when {
                override == null -> Unit
                isRetiredProvider(override) -> cleaned.remove("providerOverwrite")
                else -> cleaned["providerOverwrite"] = pruneModelLinks(override, removedModelIds)
            }
            if (cleaned == modelFields) model else JsonObject(cleaned)
        }
        if (cleanedModels == models) return provider
        val cleanedProvider = LinkedHashMap(fields)
        cleanedProvider["models"] = JsonArray(cleanedModels)
        return JsonObject(cleanedProvider)
    }

    private fun removeModelReference(
        fields: MutableMap<String, JsonElement>,
        key: String,
        removedModelIds: Set<String>,
    ) {
        if (idOf(fields[key]) in removedModelIds) fields.remove(key)
    }

    private fun isRetiredProvider(provider: JsonElement?): Boolean =
        stringValue(field(provider, "type")) in RETIRED_TYPES

    private fun modelsOf(provider: JsonElement): List<JsonElement> =
        field(provider, "models") as? JsonArray ?: emptyList()

    private fun addId(ids: MutableSet<String>, entry: JsonElement) {
        entryId(entry)?.let(ids::add)
    }

    private fun entryId(entry: JsonElement): String? = idOf(field(entry, "id"))

    private fun idOf(value: JsonElement?): String? =
        stringValue(value)?.lowercase(Locale.ROOT)

    private fun stringValue(value: JsonElement?): String? {
        val primitive = value as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun field(element: JsonElement?, key: String): JsonElement? =
        (element as? JsonObject)?.get(key)
}

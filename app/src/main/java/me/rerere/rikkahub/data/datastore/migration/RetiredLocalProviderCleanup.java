package me.rerere.rikkahub.data.datastore.migration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import kotlinx.serialization.json.JsonArray;
import kotlinx.serialization.json.JsonElement;
import kotlinx.serialization.json.JsonElementKt;
import kotlinx.serialization.json.JsonObject;
import kotlinx.serialization.json.JsonPrimitive;

/** 在反序列化 Settings 之前，清理退役的本地推理提供商及其可确认的设置引用。 */
final class RetiredLocalProviderCleanup {
    private static final List<String> RETIRED_TYPES = Arrays.asList("litert", "gguf", "onnx");
    private static final List<String> AUTO_MODEL_FIELDS = Arrays.asList(
            "chatModelId", "fastModelId", "translateModeId");
    private static final List<String> RESET_MODEL_FIELDS = Arrays.asList(
            "memoryModelId", "modelFingerprintModelId", "imageGenerationModelId", "ocrModelId");

    private RetiredLocalProviderCleanup() {}

    static boolean mightContainRetiredType(String raw) {
        if (raw == null) return false;
        // 有转义时交给 JSON 解析，兼容以 Unicode 转义保存的类型名。
        if (raw.indexOf('\\') >= 0) return true;
        for (String type : RETIRED_TYPES) {
            if (raw.contains('"' + type + '"')) return true;
        }
        return false;
    }

    static boolean containsRetiredProvider(JsonArray providers) {
        if (providers == null) return false;
        for (JsonElement provider : providers) {
            if (hasRetiredType(provider)) return true;
        }
        return false;
    }

    private static boolean hasRetiredType(JsonElement provider) {
        if (isRetiredProvider(provider)) return true;
        for (JsonElement model : modelsOf(provider)) {
            JsonElement override = field(model, "providerOverwrite");
            if (override != null && hasRetiredType(override)) return true;
        }
        return false;
    }

    /** 历史会话的模型快照继续走现有的失效模型回退。 */
    static void pruneSettings(Map<String, JsonElement> root, String autoModelId) {
        if (!(root.get("providers") instanceof JsonArray providers) || !containsRetiredProvider(providers)) {
            return;
        }

        List<JsonElement> keptProviders = new ArrayList<>();
        Set<String> removedProviderIds = new HashSet<>();
        Set<String> removedModelIds = new HashSet<>();
        for (JsonElement provider : providers) {
            if (isRetiredProvider(provider)) {
                addId(removedProviderIds, provider);
                for (JsonElement model : modelsOf(provider)) addId(removedModelIds, model);
            } else {
                keptProviders.add(provider);
            }
        }
        // 保留的提供商或模型仍拥有同一 ID 时，继续保留引用。
        for (JsonElement provider : keptProviders) {
            removedProviderIds.remove(entryId(provider));
            for (JsonElement model : modelsOf(provider)) removedModelIds.remove(entryId(model));
        }
        keptProviders.replaceAll(provider -> pruneModelLinks(provider, removedModelIds));
        root.put("providers", new JsonArray(keptProviders));
        pruneGroupAssignments(root, removedProviderIds);
        if (!removedModelIds.isEmpty()) {
            pruneModelSelections(root, removedModelIds, autoModelId);
        }
    }

    private static void pruneGroupAssignments(Map<String, JsonElement> root, Set<String> removedProviderIds) {
        if (removedProviderIds.isEmpty() || !(root.get("providerGroupAssignments") instanceof JsonObject groups)) {
            return;
        }
        Map<String, JsonElement> cleaned = new LinkedHashMap<>(groups);
        boolean removed = cleaned.keySet().removeIf(id -> removedProviderIds.contains(id.toLowerCase(Locale.ROOT)));
        if (removed) root.put("providerGroupAssignments", new JsonObject(cleaned));
    }

    private static void pruneModelSelections(
            Map<String, JsonElement> root, Set<String> removedModelIds, String autoModelId) {
        if (root.get("favoriteModels") instanceof JsonArray favorites) {
            List<JsonElement> cleaned = new ArrayList<>(favorites);
            if (cleaned.removeIf(item -> removedModelIds.contains(idOf(item)))) {
                root.put("favoriteModels", new JsonArray(cleaned));
            }
        }
        for (String field : AUTO_MODEL_FIELDS) {
            if (removedModelIds.contains(idOf(root.get(field)))) {
                root.put(field, JsonElementKt.JsonPrimitive(autoModelId));
            }
        }
        for (String field : RESET_MODEL_FIELDS) removeModelReference(root, field, removedModelIds);
        if (root.get("assistants") instanceof JsonArray assistants) {
            List<JsonElement> cleaned = new ArrayList<>(assistants.size());
            for (JsonElement assistant : assistants) cleaned.add(pruneAssistantLinks(assistant, removedModelIds));
            if (!cleaned.equals(assistants)) root.put("assistants", new JsonArray(cleaned));
        }
    }

    private static JsonElement pruneAssistantLinks(JsonElement assistant, Set<String> removedModelIds) {
        if (!(assistant instanceof JsonObject fields)) return assistant;
        Map<String, JsonElement> cleaned = new LinkedHashMap<>(fields);
        removeModelReference(cleaned, "chatModelId", removedModelIds);
        removeModelReference(cleaned, "dreamingModelId", removedModelIds);
        if (fields.get("heartbeat") instanceof JsonObject heartbeat
                && removedModelIds.contains(idOf(heartbeat.get("modelId")))) {
            Map<String, JsonElement> cleanedHeartbeat = new LinkedHashMap<>(heartbeat);
            cleanedHeartbeat.remove("modelId");
            cleaned.put("heartbeat", new JsonObject(cleanedHeartbeat));
        }
        return cleaned.equals(fields) ? assistant : new JsonObject(cleaned);
    }

    private static JsonElement pruneModelLinks(JsonElement provider, Set<String> removedModelIds) {
        if (!(provider instanceof JsonObject fields) || !(fields.get("models") instanceof JsonArray models)) {
            return provider;
        }
        List<JsonElement> cleanedModels = new ArrayList<>(models.size());
        for (JsonElement model : models) {
            if (!(model instanceof JsonObject modelFields)) {
                cleanedModels.add(model);
                continue;
            }
            Map<String, JsonElement> cleaned = new LinkedHashMap<>(modelFields);
            removeModelReference(cleaned, "ocrModelId", removedModelIds);
            JsonElement override = modelFields.get("providerOverwrite");
            if (isRetiredProvider(override)) {
                cleaned.remove("providerOverwrite");
            } else if (override != null) {
                cleaned.put("providerOverwrite", pruneModelLinks(override, removedModelIds));
            }
            cleanedModels.add(cleaned.equals(modelFields) ? model : new JsonObject(cleaned));
        }
        if (cleanedModels.equals(models)) return provider;
        Map<String, JsonElement> cleanedProvider = new LinkedHashMap<>(fields);
        cleanedProvider.put("models", new JsonArray(cleanedModels));
        return new JsonObject(cleanedProvider);
    }

    private static void removeModelReference(Map<String, JsonElement> fields, String key, Set<String> removedModelIds) {
        if (removedModelIds.contains(idOf(fields.get(key)))) fields.remove(key);
    }

    private static boolean isRetiredProvider(JsonElement provider) {
        return RETIRED_TYPES.contains(stringValue(field(provider, "type")));
    }

    private static List<JsonElement> modelsOf(JsonElement provider) {
        return field(provider, "models") instanceof JsonArray models ? models : Collections.emptyList();
    }

    private static void addId(Set<String> ids, JsonElement entry) {
        String id = entryId(entry);
        if (id != null) ids.add(id);
    }

    private static String entryId(JsonElement entry) {
        return idOf(field(entry, "id"));
    }

    private static String idOf(JsonElement value) {
        String text = stringValue(value);
        return text == null ? null : text.toLowerCase(Locale.ROOT);
    }

    private static String stringValue(JsonElement value) {
        return value instanceof JsonPrimitive primitive && primitive.isString() ? primitive.getContent() : null;
    }

    private static JsonElement field(JsonElement element, String key) {
        return element instanceof JsonObject object ? object.get(key) : null;
    }
}

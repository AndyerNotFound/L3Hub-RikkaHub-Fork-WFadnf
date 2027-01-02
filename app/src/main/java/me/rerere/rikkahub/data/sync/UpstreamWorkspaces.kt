package me.rerere.rikkahub.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 原版只允许一个本地工作区，且它必须是主工作区。其余工作区只保留远程的。 */
internal class UpstreamWorkspaces(private val localIds: Set<String> = emptySet()) {
    fun convert(fields: JsonObject, folderIds: List<String> = emptyList()): JsonObject {
        val ids = folderIds.ifEmpty { fields.boundIds() }.distinct()
        if (ids.isEmpty() && "workspaceIds" !in fields) return fields
        val primary = ids.firstOrNull { it in localIds } ?: ids.firstOrNull()
        val extra = ids.filter { it != primary && it !in localIds }
        return JsonObject(fields.toMutableMap().apply {
            remove("workspaceIds")
            put("workspaceId", JsonPrimitive(primary))
            put("extraWorkspaceIds", JsonArray(extra.map { JsonPrimitive(it) }))
        })
    }

    /** 文件夹绑定在本仓优先于会话；原版没有文件夹绑定，改写到会话快照。 */
    fun conversation(
        config: String,
        folderIds: List<String>,
        cwd: String,
        cwds: String,
        assistant: JsonObject?,
    ): Pair<String, String> {
        val original = parseObject(config)
        // 没有快照的旧会话继续跟随助手。只有文件夹接管绑定时才需要补快照。
        val fields = when {
            original != null -> original
            folderIds.isNotEmpty() -> JsonObject(assistant.orEmpty().filterKeys { it in CONVERSATION_FIELDS })
            else -> null
        }
        val source = fields ?: assistant
        // 与 Assistant.withConversation 一致：旧会话的附加绑定为空时才从助手继承。
        val inherited = assistant?.get("workspaceIds") as? JsonArray
        val effective = if (original != null && folderIds.isEmpty() && !inherited.isNullOrEmpty() &&
            (original["workspaceIds"] as? JsonArray).isNullOrEmpty() && "extraWorkspaceIds" !in original
        ) {
            JsonObject(original + ("workspaceIds" to inherited))
        } else source
        val binding = effective?.let { convert(it, folderIds) }
        val primary = binding?.string("workspaceId")
        val previous = folderIds.firstOrNull() ?: effective?.boundIds()?.firstOrNull()
        // 换主工作区时不能把原主工作区的相对目录套到另一台机器上。
        val directory = primary?.let { parseObject(cwds)?.string(it) }
            ?: cwd.takeIf { primary == previous }.orEmpty()
        val converted = if (fields == null || binding == null) "" else UpstreamCompat.mapReasoning(binding).toString()
        return converted to directory
    }

    private fun JsonObject.boundIds(): List<String> = buildList {
        string("workspaceId")?.let { add(it) }
        for (key in listOf("workspaceIds", "extraWorkspaceIds")) {
            (this@boundIds[key] as? JsonArray)?.forEach { value ->
                (value as? JsonPrimitive)?.contentOrNull?.let { add(it) }
            }
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun parseObject(raw: String): JsonObject? = if (raw.isBlank()) null else
        runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    private companion object {
        val CONVERSATION_FIELDS = setOf(
            "chatModelId", "reasoningLevel", "enableWebSearch", "mcpServers", "enabledSkills",
        )
    }
}

package me.rerere.rikkahub.data.sync

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.provider.splitApiKeys
import me.rerere.rikkahub.data.files.FileFolders

/**
 * 仅用于原版兼容 ZIP。版本和指纹来自 rikkahub/rikkahub 标签 3.5.1 (d5ff9163d) 的
 * app/schemas/me.rerere.rikkahub.data.db.AppDatabase/36.json，不是本仓的 Room 迁移版本。
 * 升级时同时核对 [UpstreamDatabase] 的列、原版 BackupManager 和设置的序列化取值。
 */
internal object UpstreamCompat {
    const val TARGET_VERSION = "3.5.1"
    const val TARGET_DB_VERSION = 36
    const val TARGET_IDENTITY_HASH = "8f4773902922a17974986d8e4646c090"

    /** 原版的 filesDir；不改写过去，原版按备份里的路径找不到任何附件 */
    const val TARGET_FILES_DIR = "/data/user/0/me.rerere.rikkahub/files"

    /** 原版打包与恢复都只认这几个目录；`images/` 不在其中，带过去也会被忽略 */
    val ATTACHMENT_FOLDERS = listOf(
        FileFolders.UPLOAD,
        FileFolders.SKILLS,
        FileFolders.FONTS,
        FileFolders.MEDIA_CREATION,
    )

    val NESTED_ATTACHMENT_FOLDERS = setOf(FileFolders.SKILLS, FileFolders.MEDIA_CREATION)

    /** 原版 `ProviderSetting` 认识的类型；Fork 独有的类型会让整份设置解码失败 */
    private val PROVIDER_TYPES = setOf("openai", "google", "claude", "chatgpt", "grok")

    /** 原版 `ModelType` 的取值；OCR 模型原版没有，留着同样会让整份设置解码失败 */
    private val MODEL_TYPES = setOf("CHAT", "IMAGE", "EMBEDDING")

    /** 原版 `LocalToolOption` 认得的本地工具；助手中的 `sub_agent` 与 `todo` 会让列表整份解码失败 */
    private val LOCAL_TOOLS = setOf(
        "ask_user",
        "calendar",
        "chart_display",
        "clipboard",
        "javascript_engine",
        "phone_use",
        "screen_time",
        "time_info",
        "tts",
    )

    /** 原版 `Avatar` 的三个子类；Fork 新增的 `Video` 换成空头像 */
    private val AVATAR_TYPES = setOf(
        "me.rerere.rikkahub.data.model.Avatar.Dummy",
        "me.rerere.rikkahub.data.model.Avatar.Emoji",
        "me.rerere.rikkahub.data.model.Avatar.Image",
    )
    private const val AVATAR_DUMMY = "me.rerere.rikkahub.data.model.Avatar.Dummy"

    private val MODALITIES = setOf("TEXT", "IMAGE")

    fun downgradeSettings(settingsJson: String): String =
        downgradeSettings(Json.parseToJsonElement(settingsJson).jsonObject, UpstreamWorkspaces())

    fun downgradeSettings(settings: JsonObject, workspaces: UpstreamWorkspaces): String {
        // 只转换有明确语义的字段，避免改写 MCP 输入 schema、自定义请求体等用户 JSON 中的同名键。
        val fields = mapReasoning(settings).toMutableMap()
        fields.convertList("providers") { downgradeProvider(it) }
        fields.convertList("assistants") { assistant ->
            val result = mapReasoning(workspaces.convert(assistant)).toMutableMap()
            result.convertList("localTools") { tool -> tool.takeIf { it.string("type") in LOCAL_TOOLS } }
            result.convertAvatar("avatar")
            if (result["backgroundIsVideo"] == JsonPrimitive(true)) result.remove("background")
            JsonObject(result)
        }
        (fields["displaySetting"] as? JsonObject)?.let { display ->
            fields["displaySetting"] = JsonObject(display.toMutableMap().apply {
                convertAvatar("userAvatar")
                convertBackgroundEffect()
            })
        }
        fields.convertBackgroundEffect()
        // 原版的 DeepSeek 语音请求会自己拼 /v1/tools/...，不能再带一个 /v1。
        for (key in listOf("ttsProviders", "asrProviders")) {
            fields.convertList(key) { provider ->
                val base = provider.string("baseUrl")?.trim()?.trimEnd('/')
                if (provider.string("type") == "deepseek" && base != null && base.endsWith("/v1")) {
                    JsonObject(provider + ("baseUrl" to JsonPrimitive(base.removeSuffix("/v1"))))
                } else provider
            }
        }
        return BackupPaths.rewrite(JsonObject(fields).toString(), File(TARGET_FILES_DIR))
    }

    fun mapReasoning(fields: JsonObject): JsonObject = JsonObject(fields.mapValues { (key, value) ->
        when (key) {
            "reasoningLevel", "fastModelReasoningLevel", "memoryModelReasoningLevel" -> when (value) {
                JsonPrimitive("minimal") -> JsonPrimitive("low")
                JsonPrimitive("ultra") -> JsonPrimitive("max")
                else -> value
            }
            else -> value
        }
    })

    private fun downgradeProvider(provider: JsonObject): JsonObject? {
        if (provider.string("type") !in PROVIDER_TYPES) return null
        val fields = provider.toMutableMap()
        if (provider.string("type") == "chatgpt") fields.remove("credential")
        // 原版轮询 apiKey 中的全部条目，不认识停用列表，不能让已停用的密钥重新参与请求。
        val disabled = (fields.remove("disabledApiKeys") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        fields.remove("apiKeyLabels")
        if (disabled.isNotEmpty()) {
            val enabled = provider.string("apiKey").orEmpty().splitApiKeys() - disabled
            fields["apiKey"] = JsonPrimitive(enabled.joinToString("\n"))
        }
        fields.convertList("models") { model ->
            // 未写 type 的旧模型在原版中默认为 CHAT。
            if ("type" in model && model.string("type") !in MODEL_TYPES) return@convertList null
            val result = model.toMutableMap()
            result.remove("apiKeys")
            for (key in listOf("inputModalities", "outputModalities")) {
                val values = model[key] as? JsonArray ?: continue
                val kept = values.filter { (it as? JsonPrimitive)?.contentOrNull in MODALITIES }
                result[key] = JsonArray(kept.ifEmpty { listOf(JsonPrimitive("TEXT")) })
            }
            (model["providerOverwrite"] as? JsonObject)?.let { nested ->
                val compatible = downgradeProvider(nested)
                if (compatible == null) result.remove("providerOverwrite") else result["providerOverwrite"] = compatible
            }
            JsonObject(result)
        }
        return JsonObject(fields)
    }

    private fun MutableMap<String, JsonElement>.convertBackgroundEffect() {
        if (this["backgroundEffectType"] == JsonPrimitive("off")) {
            this["backgroundEffectType"] = JsonPrimitive("blur")
            this["enableBlurEffect"] = JsonPrimitive(false)
        }
    }

    private fun MutableMap<String, JsonElement>.convertAvatar(key: String) {
        if (key in this && (this[key] as? JsonObject)?.string("type") !in AVATAR_TYPES) {
            this[key] = JsonObject(mapOf("type" to JsonPrimitive(AVATAR_DUMMY)))
        }
    }

    private fun MutableMap<String, JsonElement>.convertList(key: String, convert: (JsonObject) -> JsonObject?) {
        val items = this[key] as? JsonArray ?: return
        this[key] = JsonArray(items.mapNotNull { (it as? JsonObject)?.let(convert) })
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

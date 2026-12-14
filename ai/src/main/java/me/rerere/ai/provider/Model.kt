package me.rerere.ai.provider

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

const val DEFAULT_MAX_OUTPUT_TOKENS = 65_536

@Serializable
data class Model(
    val modelId: String = "",
    val displayName: String = "",
    val id: Uuid = Uuid.random(),
    val type: ModelType = ModelType.CHAT,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBodies: List<CustomBody> = emptyList(),
    val inputModalities: List<Modality> = listOf(Modality.TEXT),
    val outputModalities: List<Modality> = listOf(Modality.TEXT),
    val abilities: List<ModelAbility> = emptyList(),
    val tools: Set<BuiltInTools> = emptySet(),
    // 这个模型看不了图时用来识别图片的辅助模型；为空时用设置里的全局 OCR 模型
    val ocrModelId: Uuid? = null,
    val providerOverwrite: ProviderSetting? = null,
    // 这个模型只能用的 Key，存 Key 文本（见 ProviderSetting.ApiKey）。
    // 空列表表示沿用提供商全部启用的 Key；同一个模型按 Key 分组各存一条时，各自只认自己的 Key，
    // 请求不会串到别的分组（见 SettingsExt.findProvider）
    val apiKeys: List<String> = emptyList(),
    // 这条模型只能用的登录账号，存 AccountBinding 的 id（见 ProviderSetting.Account.accounts）。
    // 空列表表示不绑定，按提供商自己的顺序路由；同一个模型按账号分组各存一条时，
    // 各自只走自己那个账号，被拒绝也不会偷偷换号
    val accountIds: List<Uuid> = emptyList(),
    // 上下文窗口大小(token)
    val contextLength: Int = 1_000_000,
    // Input MAX 门限 (token)，null 表示未设置；旧 MAX 数值直接沿用为 Input 上限。
    // 保留 maxContextTokens 存储字段，兼容旧设置与备份，不改数据库版本。
    val maxContextTokens: Int? = null,
    // Output 进度的参考上限，只用于显示，不覆盖助手的 maxTokens 请求参数
    val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    // Input 到达 MAX 时是否强制阻止发送; 关闭后只提醒, 仍然可以发送
    val enforceMaxContext: Boolean = true,
    // MAX 未设置且此项开启时自动填预设；保持旧设置的字段名
    val contextThresholdsAuto: Boolean = true,
    // 模型计费单价，各项为 0 表示不单独计费
    val pricing: ModelPricing = ModelPricing(),
)

/**
 * 按空格分隔的关键词筛选模型：忽略大小写，每个关键词都要命中模型 ID 或显示名称的一部分，
 * 关键词之间不要求顺序。没有关键词时返回原列表。
 */
fun List<Model>.filterByKeywords(query: String): List<Model> {
    val keywords = query.split(" ").filter { it.isNotBlank() }
    if (keywords.isEmpty()) return this
    return filter { model ->
        keywords.all { keyword ->
            model.modelId.contains(keyword, ignoreCase = true) ||
                model.displayName.contains(keyword, ignoreCase = true)
        }
    }
}

@Serializable
enum class ModelType {
    CHAT,
    IMAGE,
    EMBEDDING,

    /** 专用 OCR 模型：请求走提供商的 OCR 接口，只用于识图，不参与聊天 */
    OCR,
}

@Serializable
enum class Modality {
    TEXT,
    IMAGE,
    VIDEO,
    AUDIO,
}

@Serializable
enum class ModelAbility {
    TOOL,
    REASONING,
}

// 模型(提供商)提供的内置工具选项
@Serializable
sealed class BuiltInTools {
    // https://ai.google.dev/gemini-api/docs/google-search?hl=zh-cn
    @Serializable
    @SerialName("search")
    data object Search : BuiltInTools()

    // https://ai.google.dev/gemini-api/docs/url-context?hl=zh-cn
    @Serializable
    @SerialName("url_context")
    data object UrlContext : BuiltInTools()

    @Serializable
    @SerialName("image_generation")
    data object ImageGeneration : BuiltInTools()
}

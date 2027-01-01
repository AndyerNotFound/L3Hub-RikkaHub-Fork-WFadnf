package me.rerere.rikkahub.ui.pages.setting.components

import kotlin.reflect.KClass
import me.rerere.ai.provider.ProviderSetting

/** 编辑页的协议类型；Responses 沿用 OpenAI 的存储格式，兼容已有配置与导入导出。 */
internal enum class ProviderEditorType(
    val displayName: String,
    val providerClass: KClass<out ProviderSetting.ApiKey>,
) {
    OPENAI("OpenAI", ProviderSetting.OpenAI::class),
    RESPONSE("Responses", ProviderSetting.OpenAI::class),
    GOOGLE("Google", ProviderSetting.Google::class),
    CLAUDE("Claude", ProviderSetting.Claude::class),
}

internal val ProviderSetting.ApiKey.editorType: ProviderEditorType
    get() = when (this) {
        is ProviderSetting.OpenAI -> if (useResponseApi) ProviderEditorType.RESPONSE else ProviderEditorType.OPENAI
        is ProviderSetting.Google -> ProviderEditorType.GOOGLE
        is ProviderSetting.Claude -> ProviderEditorType.CLAUDE
    }

internal fun ProviderSetting.ApiKey.withEditorType(type: ProviderEditorType): ProviderSetting.ApiKey {
    if (editorType == type) return this

    // 同属 OpenAI 时 convertTo 会返回原实例，只复制协议标记，不改地址、路径或其他配置。
    val converted = convertTo(type.providerClass) as ProviderSetting.ApiKey
    return if (converted is ProviderSetting.OpenAI) {
        converted.copy(useResponseApi = type == ProviderEditorType.RESPONSE)
    } else {
        converted
    }
}

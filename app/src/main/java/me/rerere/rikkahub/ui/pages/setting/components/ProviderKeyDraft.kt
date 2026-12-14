package me.rerere.rikkahub.ui.pages.setting.components

import kotlin.uuid.Uuid
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.splitApiKeys

// 编辑中用卡片 ID 而不是密钥文本或列表下标。替换密钥时保留该卡的标签和启用状态。
internal data class ProviderKeyDraft(
    val value: String = "",
    val label: String = "",
    val enabled: Boolean = true,
    val id: String = Uuid.random().toString(),
)

internal fun ProviderSetting.ApiKey.keyDrafts(): List<ProviderKeyDraft> = apiKey.splitApiKeys().map { key ->
    ProviderKeyDraft(key, apiKeyLabels[key].orEmpty(), key !in disabledApiKeys)
}.ifEmpty { listOf(ProviderKeyDraft()) }

internal fun MutableList<ProviderKeyDraft>.editKey(index: Int, text: String) {
    // 兼容粘贴多行/逗号分隔的旧配置，新增卡片不继承第一张的备注和开关。
    val keys = text.splitApiKeys()
    this[index] = this[index].copy(value = keys.firstOrNull().orEmpty())
    if (keys.size > 1) addAll(index + 1, keys.drop(1).map { ProviderKeyDraft(it) })
}

internal fun ProviderSetting.ApiKey.withKeyDrafts(rows: List<ProviderKeyDraft>): ProviderSetting.ApiKey {
    val keys = rows.filter { it.value.isNotBlank() }
    val text = keys.joinToString("\n") { it.value }
    val disabled = keys.filterNot { it.enabled }.map { it.value }
    val labels = keys.filter { it.label.isNotBlank() }.associate { it.value to it.label }
    return when (this) {
        is ProviderSetting.OpenAI -> copy(apiKey = text, disabledApiKeys = disabled, apiKeyLabels = labels)
        is ProviderSetting.Google -> copy(apiKey = text, disabledApiKeys = disabled, apiKeyLabels = labels)
        is ProviderSetting.Claude -> copy(apiKey = text, disabledApiKeys = disabled, apiKeyLabels = labels)
    }
}

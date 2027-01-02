package me.rerere.ai.provider

import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * 提供商的额度状态，由 [Provider.getQuota] 返回。
 *
 * 按语义而不是按提供商分类型，界面按类型分别展示；新的提供商优先复用已有类型。
 */
sealed interface ProviderQuota {
    /**
     * 余额。用户自定义查询（[QuotaQuery]）的结果都归到这里。
     *
     * [secondary] 是同一次查询里的第二条余额（如 DeepSeek 账号的赠金），没有时为空、界面不显示。
     */
    data class Balance(
        val value: String,
        val secondary: String? = null,
        /** 按账号拆开的余额，只有多账号的提供商给；界面在设置的用量卡里展开 */
        val accounts: List<AccountBalance> = emptyList(),
    ) : ProviderQuota

    /** 单个账号的余额：主值是充值余额，[secondary] 是赠金 */
    data class AccountBalance(
        val label: String,
        val value: String,
        val secondary: String? = null,
    )

    /** 订阅制的用量限制，按时间窗口统计已用比例 */
    data class UsageLimits(
        val windows: List<UsageWindow>,
        // 已经触发限额，暂时不能继续使用
        val limitReached: Boolean,
    ) : ProviderQuota
}

data class UsageWindow(
    // 0~100
    val usedPercent: Double,
    // 窗口长度，未知时为 null
    val windowMinutes: Int?,
    val resetsAt: Instant?,
)

/**
 * 用户自定义的额度查询，只有 API Key 类提供商有。账号类的查询写死在各自的 Provider 里，
 * 不让用户配置，账号凭据就不会被发往自定义地址。
 *
 * [url]、[headers] 的值和 [body] 可以引用 [VARIABLES] 里的变量，写作 `{{apiKey}}`。
 * [body] 只在 [method] 为 POST 时发送，按 JSON 发出。
 * 查询结果按 [resultPath] 从响应 JSON 里取值，表达式语法见 `evaluateJsonExpr`。
 */
@Serializable
data class QuotaQuery(
    val enabled: Boolean = false,
    val method: QuotaQueryMethod = QuotaQueryMethod.GET,
    val url: String = "{{baseUrl}}/credits",
    // 鉴权头也在这里配置，默认值按提供商类型给
    val headers: List<CustomHeader> = listOf(CustomHeader("Authorization", "Bearer {{apiKey}}")),
    val body: String = "",
    val resultPath: String = "data.total_usage",
    // 余额小于或等于这个值时界面标红预警，空串表示不预警；支持 10、CNY 10、$10、10 USD 等写法
    val balanceWarning: String = "",
) {
    companion object {
        const val VARIABLE_BASE_URL = "baseUrl"

        // 填了多个 key 时取其中一个，和对话请求一样轮换
        const val VARIABLE_API_KEY = "apiKey"

        val VARIABLES = listOf(VARIABLE_BASE_URL, VARIABLE_API_KEY)
    }
}

@Serializable
enum class QuotaQueryMethod {
    GET,
    POST,
}

/** 是否有额度可查，界面据此决定要不要显示 */
val ProviderSetting.supportsQuota: Boolean
    get() = when (this) {
        is ProviderSetting.ApiKey -> quotaQuery.enabled
        is ProviderSetting.Grok -> credential != null
        is ProviderSetting.DeepSeekAccount -> credential != null
        // OpenAI 没有开放用量接口，只能去 ChatGPT 设置里看
        is ProviderSetting.ChatGPT -> false
    }

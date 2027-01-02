package me.rerere.ai.provider

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.uuid.Uuid

/** 账号登录得到的 OAuth 凭据 */
@Serializable
data class OAuthCredential(
    val accessToken: String,
    val refreshToken: String? = null,
    // access token 过期时间（毫秒时间戳），0 表示未知
    val expiresAt: Long = 0L,
    // 厂商侧的账号 ID，只用于区分账号
    val accountId: String? = null,
    // 仅用于界面展示
    val email: String? = null,
    val displayName: String? = null,
    val plan: String? = null,
) {
    override fun toString(): String =
        "OAuthCredential(accessToken=${accessToken.masked()}, refreshToken=${refreshToken?.masked()}, " +
            "expiresAt=$expiresAt, accountId=$accountId, email=$email, displayName=$displayName, plan=$plan)"

    private fun String.masked(): String = if (length <= 8) "***" else "${take(4)}***${takeLast(4)}"
}

/** 账号型提供商里的一份登录；多账号时按列表顺序路由 */
@Serializable
data class AccountBinding(
    val id: Uuid = Uuid.random(),
    val credential: OAuthCredential,
    // 手动停用的账号不参与路由，凭据仍然保留
    val disabled: Boolean = false,
)

/**
 * RikkaHub 在某个 ChatGPT 账号的某个工作区下的客户端注册，首次登录时由 OpenAI 签发。
 * 同一个邮箱可以有多份，用 [clientId] 区分。
 *
 * 里面没有密钥。退出登录后也保留，再次登录同一账号时沿用，用户在 ChatGPT 里设置的用量上限才不会丢。
 */
@Serializable
data class ChatGPTRegistration(
    val clientId: String,
    // ID token 的 sub，重新登录时用来确认还是同一个账号。已经签发、但登录没走完时还不知道
    val subject: String? = null,
    val email: String? = null,
    // 用户是否允许使用套餐额度，没允许时下次登录要重新征求同意
    val planUsageGranted: Boolean = true,
)

@Serializable
enum class ClaudePromptCacheTtl(val apiValue: String?) {
    @SerialName("5m")
    FIVE_MINUTES(null),

    @SerialName("1h")
    ONE_HOUR("1h")
}

/**
 * 是否支持模型内置联网搜索（[BuiltInTools.Search]）。
 *
 * OpenAI 兼容提供商只有 Responses API 有 `web_search` 工具，Chat Completions 没有。
 */
val ProviderSetting.supportsBuiltInSearch: Boolean
    get() = when (this) {
        is ProviderSetting.OpenAI -> useResponseApi
        is ProviderSetting.Google -> true
        is ProviderSetting.Claude -> true
        // DeepSeek 账号走 Messages 协议，联网搜索是客户端工具，不是服务端内置工具
        is ProviderSetting.DeepSeekAccount -> false
        is ProviderSetting.Account -> true
    }

/**
 * 当前提供商能不能真的发出这个内置工具。
 *
 * 界面按它决定模型编辑页列出哪些开关。列出来却发不出去的开关只会把功能弄坏：账号型提供商
 * 走 Messages 协议，模型上留着 web_search 时请求里没有它，客户端搜索又会以为已经有服务端搜索。
 */
fun ProviderSetting.supportsBuiltInTool(tool: BuiltInTools): Boolean = when (tool) {
    BuiltInTools.Search -> supportsBuiltInSearch
    // 只有 Gemini 的接口认 urlContext，其余实现里这一项是空转
    BuiltInTools.UrlContext -> this is ProviderSetting.Google
    // image_generation 是 Responses 协议的服务端工具
    BuiltInTools.ImageGeneration ->
        this is ProviderSetting.ChatGPT || this is ProviderSetting.Grok ||
            (this is ProviderSetting.OpenAI && useResponseApi)
}

// 配置卡片、分组和故障转移使用同一套分隔规则，兼容旧版的多行和逗号列表。
private val API_KEY_SEPARATOR = Regex("[\\s,]+")

fun String.splitApiKeys(): List<String> = split(API_KEY_SEPARATOR)
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()

/** 启用中的 Key，保持配置顺序；停用的 Key 不参与请求，也不单独分组 */
val ProviderSetting.ApiKey.availableKeys: List<String>
    get() = apiKey.splitApiKeys() - disabledApiKeys.toSet()

/** 这个 Key 的备注，没写过备注时返回 null */
fun ProviderSetting.ApiKey.keyLabel(key: String): String? =
    apiKeyLabels[key]?.trim()?.takeIf { it.isNotEmpty() }

/**
 * 掩码后的 Key：没有备注时用它给分组起一个能认人的名字。
 *
 * 短 Key 也要留住首尾，否则几把同样短的 Key 会撞出同一个名字。
 */
fun maskedKey(key: String): String = when {
    key.length <= 4 -> "••••"
    key.length <= 12 -> "${key.take(2)}••${key.takeLast(2)}"
    else -> "${key.take(4)}••••${key.takeLast(4)}"
}

@Serializable
sealed class ProviderSetting {
    abstract val id: Uuid
    abstract val enabled: Boolean
    abstract val name: String
    abstract val models: List<Model>
    abstract val customHeaders: List<CustomHeader>

    /**
     * 请求频率、时间段限额、定时锁定、余额刷新和请求覆写。
     *
     * 具体的设置类型都把它作为构造参数，`copy()` 时不会丢；本地模型没有覆写请求的入口，
     * 但同样可以设置频率限制和锁定。
     */
    open val guard: ProviderGuard get() = ProviderGuard()

    abstract val builtIn: Boolean
    abstract val description:
        @Composable()
        () -> Unit
    abstract val shortDescription:
        @Composable()
        () -> Unit

    fun addModel(model: Model): ProviderSetting = copyProvider(models = models + model)

    /**
     * 从远端目录添加一条模型。
     *
     * 同一个分组（同一把 Key、同一个账号）里已经有这条就什么都不做：分页里点错一次不该多出
     * 第二条空价目的副本。别的分组里有同一个模型时沿用那一条的价目与变价规则——用户填过的价格
     * 不该因为重加一次就归零。
     */
    fun addCatalogModel(model: Model): ProviderSetting {
        val sameGroup = models.any { existing ->
            existing.modelId == model.modelId &&
                existing.apiKeys == model.apiKeys &&
                existing.accountIds == model.accountIds
        }
        if (sameGroup) return this
        val priced = models.firstOrNull { it.modelId == model.modelId && it.pricing.isConfigured }
        val entry = if (priced != null && !model.pricing.isConfigured) {
            model.copy(pricing = priced.pricing)
        } else {
            model
        }
        // 合并目录和单组目录可能复用同一远端条目，编辑和删除却只按本地 ID 定位。
        val local = if (models.any { it.id == entry.id }) entry.copy(id = Uuid.random()) else entry
        return copyProvider(models = models + local)
    }

    fun editModel(model: Model): ProviderSetting =
        copyProvider(models = models.map { if (it.id == model.id) model.copy() else it })

    fun delModel(model: Model): ProviderSetting = copyProvider(models = models.filter { it.id != model.id })

    fun moveMove(from: Int, to: Int): ProviderSetting =
        copyProvider(models = models.toMutableList().apply { add(to, removeAt(from)) })

    abstract fun copyProvider(
        id: Uuid = this.id,
        enabled: Boolean = this.enabled,
        name: String = this.name,
        models: List<Model> = this.models,
        customHeaders: List<CustomHeader> = this.customHeaders,
        builtIn: Boolean = this.builtIn,
        description: @Composable (() -> Unit) = this.description,
        shortDescription: @Composable (() -> Unit) = this.shortDescription,
        guard: ProviderGuard = this.guard,
    ): ProviderSetting

    @Serializable
    @SerialName("openai")
    data class OpenAI(
        override var id: Uuid = Uuid.random(),
        override var enabled: Boolean = true,
        override var name: String = "OpenAI",
        override var models: List<Model> = emptyList(),
        override val quotaQuery: QuotaQuery = QuotaQuery(),
        override val customHeaders: List<CustomHeader> = emptyList(),
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override var apiKey: String = "",
        // 用户手动关掉的 Key，仍然留在 apiKey 里，随时可以重新启用
        override var disabledApiKeys: List<String> = emptyList(),
        override var apiKeyLabels: Map<String, String> = emptyMap(),
        override var baseUrl: String = "https://api.openai.com/v1",
        var chatCompletionsPath: String = "/chat/completions",
        var useResponseApi: Boolean = false,
        var includeHistoryReasoning: Boolean = true,
        var responsesPath: String = "/responses",
        override val guard: ProviderGuard = ProviderGuard(),
    ) : ApiKey() {
        override fun withQuotaQuery(query: QuotaQuery): ApiKey = copy(quotaQuery = query)

        override fun withApiKey(apiKey: String): ApiKey = copy(apiKey = apiKey)

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            customHeaders: List<CustomHeader>,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
            guard: ProviderGuard,
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                customHeaders = customHeaders,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                guard = guard,
            )
        }
    }

    @Serializable
    @SerialName("google")
    data class Google(
        override var id: Uuid = Uuid.random(),
        override var enabled: Boolean = true,
        override var name: String = "Google",
        override var models: List<Model> = emptyList(),
        override val quotaQuery: QuotaQuery =
            QuotaQuery(headers = listOf(CustomHeader("x-goog-api-key", "{{apiKey}}"))),
        override val customHeaders: List<CustomHeader> = emptyList(),
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override var apiKey: String = "",
        override var disabledApiKeys: List<String> = emptyList(),
        override var apiKeyLabels: Map<String, String> = emptyMap(),
        override var baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
        var vertexAI: Boolean = false,
        var useServiceAccount: Boolean = false,
        var privateKey: String = "", // only for vertex AI service account
        var serviceAccountEmail: String = "", // only for vertex AI service account
        var location: String = "us-central1", // only for vertex AI service account
        var projectId: String = "", // only for vertex AI service account
        var useInteractionsApi: Boolean = false, // vertex AI: service account + global/us/eu location only
        override val guard: ProviderGuard = ProviderGuard(),
    ) : ApiKey() {
        override fun withQuotaQuery(query: QuotaQuery): ApiKey = copy(quotaQuery = query)

        override fun withApiKey(apiKey: String): ApiKey = copy(apiKey = apiKey)

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            customHeaders: List<CustomHeader>,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
            guard: ProviderGuard,
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                customHeaders = customHeaders,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                guard = guard,
            )
        }
    }

    @Serializable
    @SerialName("claude")
    data class Claude(
        override var id: Uuid = Uuid.random(),
        override var enabled: Boolean = true,
        override var name: String = "Claude",
        override var models: List<Model> = emptyList(),
        override val quotaQuery: QuotaQuery = QuotaQuery(headers = listOf(CustomHeader("x-api-key", "{{apiKey}}"))),
        override val customHeaders: List<CustomHeader> = emptyList(),
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override var apiKey: String = "",
        override var disabledApiKeys: List<String> = emptyList(),
        override var apiKeyLabels: Map<String, String> = emptyMap(),
        override var baseUrl: String = "https://api.anthropic.com/v1",
        var promptCaching: Boolean = false,
        var promptCacheTtl: ClaudePromptCacheTtl = ClaudePromptCacheTtl.FIVE_MINUTES,
        override val guard: ProviderGuard = ProviderGuard(),
    ) : ApiKey() {
        override fun withQuotaQuery(query: QuotaQuery): ApiKey = copy(quotaQuery = query)

        override fun withApiKey(apiKey: String): ApiKey = copy(apiKey = apiKey)

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            customHeaders: List<CustomHeader>,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
            guard: ProviderGuard,
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                customHeaders = customHeaders,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                guard = guard,
            )
        }
    }

    /** 用 API Key 鉴权、地址可以自填的提供商 */
    @Serializable
    sealed class ApiKey : ProviderSetting() {
        abstract val apiKey: String
        abstract val disabledApiKeys: List<String>

        /** 每个 Key 的自定义标签，按 Key 文本索引，只用于界面显示 */
        abstract val apiKeyLabels: Map<String, String>
        abstract val baseUrl: String

        /** 同一份配置换成另一个 Key，用于多 Key 轮询或逐个 Key 拉模型 */
        abstract fun withApiKey(apiKey: String): ApiKey

        /** 用户自定义的额度查询 */
        abstract val quotaQuery: QuotaQuery

        abstract fun withQuotaQuery(query: QuotaQuery): ApiKey
    }

    /**
     * 绑定官方账号的提供商。
     *
     * 没有 baseUrl 和 apiKey：请求地址由具体类型写死，凭据只能通过账号登录获得，保证 token
     * 不会被发到第三方地址。凭据由 app 层的账号管理负责登录、刷新和写回，界面编辑不应改动它。
     */
    @Serializable
    sealed class Account : ProviderSetting() {
        /** 未登录时为 null；多账号时是当前用于路由的那一个 */
        abstract val credential: OAuthCredential?

        /** 已登录的账号，按路由优先级排序；单账号类型就是 0 或 1 个 */
        open val accounts: List<AccountBinding>
            get() = credential?.let { listOf(AccountBinding(id = id, credential = it)) } ?: emptyList()

        /** 写回整份账号列表；单账号类型只保留第一个 */
        open fun withAccounts(accounts: List<AccountBinding>): Account =
            withCredential(accounts.firstOrNull()?.credential)

        abstract fun withCredential(credential: OAuthCredential?): Account
    }

    @Serializable
    @SerialName("chatgpt")
    data class ChatGPT(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val name: String = "ChatGPT",
        override val models: List<Model> = emptyList(),
        override val customHeaders: List<CustomHeader> = emptyList(),
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override val credential: OAuthCredential? = null,
        override val guard: ProviderGuard = ProviderGuard(),
        val registration: ChatGPTRegistration? = null,
    ) : Account() {
        override fun withCredential(credential: OAuthCredential?): Account = copy(credential = credential)

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            customHeaders: List<CustomHeader>,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
            guard: ProviderGuard,
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                customHeaders = customHeaders,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                guard = guard,
            )
        }
    }

    @Serializable
    @SerialName("grok")
    data class Grok(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val name: String = "Grok",
        override val models: List<Model> = emptyList(),
        override val customHeaders: List<CustomHeader> = emptyList(),
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override val credential: OAuthCredential? = null,
        override val guard: ProviderGuard = ProviderGuard(),
    ) : Account() {
        override fun withCredential(credential: OAuthCredential?): Account = copy(credential = credential)

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            customHeaders: List<CustomHeader>,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
            guard: ProviderGuard,
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                customHeaders = customHeaders,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                guard = guard,
            )
        }
    }

    /**
     * DeepSeek 平台账号（浏览器登录）。
     *
     * 没有 baseUrl 和 apiKey：推理走 api.deepseek.com 的 Messages 端点，只带 `x-dsh-auth-token`；
     * 模型目录、充值余额与赠金都由账号读取，地址不可改，凭据也不会被发往第三方。
     */
    @Serializable
    @SerialName("deepseek-account")
    data class DeepSeekAccount(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val name: String = "DeepSeek",
        override val models: List<Model> = emptyList(),
        override val customHeaders: List<CustomHeader> = emptyList(),
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {
            Text("用 DeepSeek 平台账号登录，不需要 API Key。模型目录、充值余额与赠金都由账号读取，接口地址固定。")
        },
        @Transient override val shortDescription: @Composable (() -> Unit) = {
            Text("账号登录 · 地址固定")
        },
        override val accounts: List<AccountBinding> = emptyList(),
        override val guard: ProviderGuard = ProviderGuard(),
    ) : Account() {
        /** 路由用的账号：第一个未停用的 */
        override val credential: OAuthCredential?
            get() = accounts.firstOrNull { !it.disabled }?.credential

        override fun withCredential(credential: OAuthCredential?): Account = copy(
            accounts = credential?.let { listOf(AccountBinding(credential = it)) } ?: emptyList()
        )

        override fun withAccounts(accounts: List<AccountBinding>): Account = copy(accounts = accounts)

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            customHeaders: List<CustomHeader>,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
            guard: ProviderGuard,
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                customHeaders = customHeaders,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                guard = guard,
            )
        }
    }

    companion object {
        val Types by lazy {
            listOf(
                OpenAI::class,
                Google::class,
                Claude::class,
            )
        }
    }
}

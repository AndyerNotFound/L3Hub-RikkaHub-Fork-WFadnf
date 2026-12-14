package me.rerere.ai.provider

import android.content.Context
import me.rerere.ai.provider.providers.chatgpt.ChatGPTProvider
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.deepseek.DeepSeekAccountProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.grok.GrokProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import me.rerere.ai.util.ImageEncodeCache
import okhttp3.OkHttpClient

/** Resolves built-in and AAR-contributed providers. */
class ProviderManager private constructor(
    private val providers: ProviderRegistry,
) {
    private var scopedProvider: ((ProviderSetting, String) -> Provider<*>?)? = null

    /** Creates a manager from preassembled contributions for JVM tests. */
    internal constructor(providerContributions: Map<String, Provider<*>>) : this(ProviderRegistry()) {
        providerContributions.forEach { (name, provider) ->
            registerProvider(name, provider)
        }
    }

    constructor(
        client: OkHttpClient,
        context: Context,
        accountCredentials: AccountCredentialProvider,
        extensionProviders: Map<String, Provider<*>> = emptyMap(),
        providerHost: (ProviderSetting) -> String? = { null },
        clientForHost: (String) -> OkHttpClient = { client },
    ) : this(ProviderRegistry()) {
        ImageEncodeCache.init(context.cacheDir)

        val factories = mapOf<String, (OkHttpClient) -> Provider<*>>(
            OPENAI to { http: OkHttpClient -> KeyFailoverProvider(OpenAIProvider(http, context)) },
            GOOGLE to { http: OkHttpClient -> KeyFailoverProvider(GoogleProvider(http, context)) },
            CLAUDE to { http: OkHttpClient -> KeyFailoverProvider(ClaudeProvider(http, context)) },
            CHATGPT to { http: OkHttpClient -> ChatGPTProvider(http, accountCredentials) },
            GROK to { http: OkHttpClient -> GrokProvider(http, accountCredentials) },
            DEEPSEEK_ACCOUNT to { http: OkHttpClient -> DeepSeekAccountProvider(http, accountCredentials) },
        )
        factories.forEach { (name, create) -> registerProvider(name, create(client)) }
        // Keep rotation counters and token caches across calls, but never share a selector across hosts.
        val scoped = LinkedHashMap<Pair<String, String>, Provider<*>>(16, 0.75f, true)
        scopedProvider = { setting, name ->
            providerHost(setting)?.let { host ->
                synchronized(scoped) {
                    scoped.getOrPut(name to host) {
                        if (scoped.size >= 64) scoped.remove(scoped.keys.first())
                        factories.getValue(name)(clientForHost(host))
                    }
                }
            }
        }

        extensionProviders.forEach { (name, provider) ->
            registerProvider(name, provider)
        }
    }

    /** Registers a provider without silently replacing an existing registration. */
    fun registerProvider(name: String, provider: Provider<*>) {
        providers.register(name, provider)
    }

    /** Returns a provider or throws [IllegalArgumentException] when its name is unknown. */
    fun getProvider(name: String): Provider<*> = providers.get(name)

    /** Resolves the provider type used by the existing persisted settings. */
    fun <T : ProviderSetting> getProviderByType(setting: T): Provider<T> {
        val name = when (setting) {
            is ProviderSetting.OpenAI -> OPENAI
            is ProviderSetting.Google -> GOOGLE
            is ProviderSetting.Claude -> CLAUDE
            is ProviderSetting.ChatGPT -> CHATGPT
            is ProviderSetting.Grok -> GROK
            is ProviderSetting.DeepSeekAccount -> DEEPSEEK_ACCOUNT
        }
        @Suppress("UNCHECKED_CAST")
        val provider = (scopedProvider?.invoke(setting, name) ?: getProvider(name)) as Provider<T>
        return if (setting.guard.defaultContentFilter) ContentFilteringProvider(provider) else provider
    }

    companion object {
        private const val OPENAI = "openai"
        private const val GOOGLE = "google"
        private const val CLAUDE = "claude"
        private const val CHATGPT = "chatgpt"
        private const val GROK = "grok"
        private const val DEEPSEEK_ACCOUNT = "deepseek-account"

        val BUILT_IN_PROVIDER_TYPES: Set<String> = setOf(
            OPENAI,
            GOOGLE,
            CLAUDE,
            CHATGPT,
            GROK,
            DEEPSEEK_ACCOUNT,
        )
    }
}

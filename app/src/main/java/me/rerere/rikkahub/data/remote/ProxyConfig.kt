package me.rerere.rikkahub.data.remote

import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.ai.provider.ProviderSetting
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import okhttp3.Authenticator as OkHttpAuthenticator
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

fun String.toProxyOrNull(): Proxy? {
    val value = trim()
    if (value.isEmpty()) return null

    val normalizedValue = if ("://" in value) value else "http://$value"
    val uri = runCatching { URI(normalizedValue) }.getOrNull() ?: return null
    val type = when (uri.scheme?.lowercase()) {
        "http", "https" -> Proxy.Type.HTTP
        "socks5" -> Proxy.Type.SOCKS
        else -> return null
    }
    val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
    val port = uri.port.takeIf { it in 1..65535 } ?: return null
    if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
    if (uri.path?.let { it.isNotEmpty() && it != "/" } == true) return null

    return Proxy(type, InetSocketAddress.createUnresolved(host, port))
}

class SettingsProxyAuthenticator(
    private val settingsStore: SettingsStore,
    private val owner: String? = null,
) : OkHttpAuthenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        val settings = settingsStore.settingsFlow.value
        val host = settings.proxyKey(owner) ?: settings.proxyKey(route?.address?.url?.host)
        val providerProxyUrl = host?.let { settings.providerProxies[it] }
        val proxyUrl = providerProxyUrl ?: settings.networkSetting.proxyUrl
        val configuredProxy = proxyUrl.toProxyOrNull() ?: return null
        if (configuredProxy.type() != Proxy.Type.HTTP || route?.proxy != configuredProxy) return null
        val username = if (providerProxyUrl != null) {
            host?.let { settings.providerProxyUsernames[it] }.orEmpty()
        } else {
            settings.networkSetting.proxyUsername
        }
        val password = if (providerProxyUrl != null) {
            host?.let { settings.providerProxyPasswords[it] }.orEmpty()
        } else {
            settings.networkSetting.proxyPassword
        }
        if (username.isEmpty()) return null
        if (response.request.header("Proxy-Authorization") != null) return null

        return response.request.newBuilder()
            .header(
                "Proxy-Authorization",
                Credentials.basic(username, password, Charsets.UTF_8),
            )
            .build()
    }
}

class SettingsSocks5Authenticator(
    private val settingsStore: SettingsStore,
) : java.net.Authenticator() {
    override fun getPasswordAuthentication(): PasswordAuthentication? {
        val settings = settingsStore.settingsFlow.value
        if (!requestingProtocol.equals("SOCKS5", ignoreCase = true)) return null
        val requestedHost = requestingHost?.removeSurrounding("[", "]")

        settings.providerProxies.forEach { (host, url) ->
            val proxy = url.toProxyOrNull() ?: return@forEach
            if (proxy.type() != Proxy.Type.SOCKS) return@forEach
            val address = proxy.address() as? InetSocketAddress ?: return@forEach
            if (requestingPort != address.port) return@forEach
            if (!requestedHost.equals(address.hostString.removeSurrounding("[", "]"), ignoreCase = true)) {
                return@forEach
            }
            val username = settings.providerProxyUsernames[host].orEmpty()
            if (username.isEmpty()) return@forEach
            return PasswordAuthentication(
                username,
                settings.providerProxyPasswords[host].orEmpty().toCharArray(),
            )
        }

        val setting = settings.networkSetting
        val configuredProxy = setting.proxyUrl.toProxyOrNull() ?: return null
        val proxyAddress = configuredProxy.address() as? InetSocketAddress ?: return null
        if (configuredProxy.type() != Proxy.Type.SOCKS) return null
        if (setting.proxyUsername.isEmpty()) return null
        if (requestingPort != proxyAddress.port) return null
        val configuredHost = proxyAddress.hostString.removeSurrounding("[", "]")
        if (!requestedHost.equals(configuredHost, ignoreCase = true)) return null

        return PasswordAuthentication(setting.proxyUsername, setting.proxyPassword.toCharArray())
    }
}

class SettingsProxySelector(
    private val settingsStore: SettingsStore,
    private val systemProxySelector: ProxySelector? = ProxySelector.getDefault(),
    private val owner: String? = null,
) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> {
        val settings = settingsStore.settingsFlow.value
        return settings.providerRoutes(owner, uri, systemProxySelector)
    }

    override fun connectFailed(uri: URI, socketAddress: SocketAddress, exception: IOException) {
        val settings = settingsStore.settingsFlow.value
        if (settings.proxyKey(owner) != null || settings.proxyKey(uri.host) != null) return
        if (shouldNotifySystemProxy(uri, settings.providerProxies, settings.networkSetting.proxyUrl)) {
            systemProxySelector?.connectFailed(uri, socketAddress, exception)
        }
    }
}

/** Provider-proxy failures must not be reported to the system selector for a direct retry. */
internal fun shouldNotifySystemProxy(uri: URI, providerProxies: Map<String, String>, globalProxyUrl: String): Boolean =
    uri.host?.let(providerProxies::containsKey) != true && globalProxyUrl.toProxyOrNull() == null

/** A configured provider proxy is fail-closed: invalid settings never fall back to another route. */
internal fun selectProxy(
    uri: URI,
    providerProxies: Map<String, String>,
    globalProxyUrl: String,
    systemProxySelector: ProxySelector?,
): List<Proxy> {
    val host = uri.host
    if (host != null && host in providerProxies) {
        val proxy = providerProxies.getValue(host).toProxyOrNull()
            ?: throw IllegalStateException("Provider proxy is invalid; request blocked to prevent a direct connection")
        return listOf(proxy)
    }
    globalProxyUrl.toProxyOrNull()?.let { return listOf(it) }
    return runCatching { systemProxySelector?.select(uri) }
        .getOrNull()
        .orEmpty()
        .ifEmpty { listOf(Proxy.NO_PROXY) }
}

/** Include all provider proxy routes when deciding whether pooled connections must be discarded. */
internal data class ProxySettingsSnapshot(
    val globalProxy: Triple<String, String, String>,
    val providerProxies: Map<String, String>,
    val providerProxyUsernames: Map<String, String>,
    val providerProxyPasswords: Map<String, String>,
)

internal fun Settings.proxySettingsSnapshot() = ProxySettingsSnapshot(
    globalProxy = Triple(
        networkSetting.proxyUrl,
        networkSetting.proxyUsername,
        networkSetting.proxyPassword,
    ),
    providerProxies = providerProxies,
    providerProxyUsernames = providerProxyUsernames,
    providerProxyPasswords = providerProxyPasswords,
)

internal fun ProviderSetting.proxyHost(): String? = when (this) {
    is ProviderSetting.OpenAI -> baseUrl.hostOf()
    is ProviderSetting.Google -> baseUrl.hostOf()
    is ProviderSetting.Claude -> baseUrl.hostOf()
    is ProviderSetting.ChatGPT -> "chatgpt.com"
    is ProviderSetting.Grok -> "api.x.ai"
    is ProviderSetting.DeepSeekAccount -> "api.deepseek.com"
    else -> null
}

private fun String.hostOf(): String? = trim().toHttpUrlOrNull()?.host

internal fun Settings.proxyKey(host: String?): String? {
    if (host == null) return null
    if (host in providerProxies) return host
    val canonical = host.removeSurrounding("[", "]").trimEnd('.')
    return providerProxies.keys.firstOrNull {
        it.removeSurrounding("[", "]").trimEnd('.').equals(canonical, ignoreCase = true)
    }
}

private fun Settings.requiredProxy(key: String): Proxy = providerProxies.getValue(key).toProxyOrNull()
    ?: throw IOException("Provider proxy is invalid; request blocked")

// The selector belongs to the provider, including when OkHttp follows a redirect or retries.
internal fun OkHttpClient.forProviderHost(store: SettingsStore, owner: String): OkHttpClient = newBuilder()
    .proxySelector(SettingsProxySelector(store, owner = owner))
    .proxyAuthenticator(SettingsProxyAuthenticator(store, owner))
    .addInterceptor { chain ->
        val settings = store.settingsFlow.value
        settings.proxyKey(owner)?.let { settings.requiredProxy(it) }
        chain.proceed(chain.request())
    }
    .addNetworkInterceptor { chain ->
        store.settingsFlow.value.checkProviderRoute(owner, chain.connection()?.route()?.proxy)
        chain.proceed(chain.request())
    }
    .build()

internal fun Settings.checkProviderRoute(host: String?, actual: Proxy?) {
    val key = proxyKey(host) ?: return
    if (actual != requiredProxy(key)) throw IOException("Provider proxy route changed; request blocked")
}

internal fun Settings.providerRoutes(owner: String?, uri: URI, system: ProxySelector?): List<Proxy> {
    val key = proxyKey(owner) ?: proxyKey(uri.host)
    if (key != null) return listOf(requiredProxy(key))
    return selectProxy(uri, providerProxies, networkSetting.proxyUrl, system)
}

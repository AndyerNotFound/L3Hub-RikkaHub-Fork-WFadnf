package me.rerere.rikkahub.data.remote

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderProxyRoutingTest {
    private val request = URI("https://api.example.test/v1/chat/completions")
    private val providerProxy = "http://127.0.0.1:8899"
    private val systemProxy = RecordingProxySelector(listOf(Proxy.NO_PROXY))

    @Test
    fun `configured provider proxy is the only route and takes precedence over global proxy`() {
        val routes = selectProxy(
            uri = request,
            providerProxies = mapOf("api.example.test" to providerProxy),
            globalProxyUrl = "http://127.0.0.1:8080",
            systemProxySelector = systemProxy,
        )

        assertEquals(1, routes.size)
        assertEquals(Proxy.Type.HTTP, routes.single().type())
        assertEquals("127.0.0.1", (routes.single().address() as InetSocketAddress).hostString)
        assertEquals(8899, (routes.single().address() as InetSocketAddress).port)
        assertFalse(routes.contains(Proxy.NO_PROXY))
        assertEquals(0, systemProxy.selected.size)
    }

    @Test
    fun `same host redirects remain on the provider proxy route`() {
        val redirected = URI("https://api.example.test/v1/redirected")

        val routes = selectProxy(
            uri = redirected,
            providerProxies = mapOf("api.example.test" to providerProxy),
            globalProxyUrl = "",
            systemProxySelector = systemProxy,
        )

        assertEquals(1, routes.size)
        assertEquals(8899, (routes.single().address() as InetSocketAddress).port)
        assertFalse(routes.contains(Proxy.NO_PROXY))
        assertEquals(0, systemProxy.selected.size)
    }

    @Test
    fun `invalid or blank provider proxy blocks request instead of falling back`() {
        listOf("not a proxy", "socks4://127.0.0.1:1080", "http://user:password@127.0.0.1:8080", "").forEach { invalid ->
            val error = assertThrows(IllegalStateException::class.java) {
                selectProxy(
                    uri = request,
                    providerProxies = mapOf("api.example.test" to invalid),
                    globalProxyUrl = "http://127.0.0.1:8080",
                    systemProxySelector = systemProxy,
                )
            }
            assertTrue(error.message.orEmpty().contains("blocked"))
            assertFalse(error.message.orEmpty().contains("password"))
        }
        assertEquals(0, systemProxy.selected.size)
    }

    @Test
    fun `unconfigured destination keeps existing global system and direct behavior`() {
        val otherHost = URI("https://search.example.test")
        val global = selectProxy(
            otherHost,
            emptyMap(),
            "http://127.0.0.1:8080",
            systemProxy,
        )
        assertEquals(1, global.size)
        assertEquals(8080, (global.single().address() as InetSocketAddress).port)

        val system = selectProxy(otherHost, emptyMap(), "invalid", systemProxy)
        assertSame(Proxy.NO_PROXY, system.single())
        assertEquals(1, systemProxy.selected.size)
        assertEquals(otherHost, systemProxy.selected.single())

        val direct = selectProxy(otherHost, emptyMap(), "", null)
        assertSame(Proxy.NO_PROXY, direct.single())
    }

    @Test
    fun `provider proxy failure is not reported to system selector as a direct fallback`() {
        assertFalse(
            shouldNotifySystemProxy(
                request,
                mapOf("api.example.test" to providerProxy),
                globalProxyUrl = "",
            ),
        )
        assertTrue(shouldNotifySystemProxy(URI("https://other.example.test"), emptyMap(), ""))
        assertFalse(
            shouldNotifySystemProxy(
                URI("https://other.example.test"),
                emptyMap(),
                globalProxyUrl = "http://127.0.0.1:8080",
            ),
        )
    }

    @Test
    fun `changing provider proxy or credentials changes pool snapshot`() {
        val original = Settings().proxySettingsSnapshot()
        val withProviderProxy = Settings(
            providerProxies = mapOf("api.example.test" to providerProxy),
        ).proxySettingsSnapshot()
        val withUsername = Settings(
            providerProxies = mapOf("api.example.test" to providerProxy),
            providerProxyUsernames = mapOf("api.example.test" to "user"),
        ).proxySettingsSnapshot()
        val withPassword = Settings(
            providerProxies = mapOf("api.example.test" to providerProxy),
            providerProxyPasswords = mapOf("api.example.test" to "password"),
        ).proxySettingsSnapshot()

        assertTrue(original != withProviderProxy)
        assertTrue(withProviderProxy != withUsername)
        assertTrue(withProviderProxy != withPassword)
    }

    @Test
    fun `cross host quota and redirect requests retain the provider proxy`() {
        val settings = Settings(providerProxies = mapOf("api.example.test" to providerProxy))
        val destination = URI("https://quota.example.test/check")
        val routes = settings.providerRoutes("API.EXAMPLE.TEST.", destination, systemProxy)
        assertEquals(listOf(providerProxy.toProxyOrNull()), routes)
        assertTrue(systemProxy.selected.isEmpty())
        settings.checkProviderRoute(request.host, routes.single())
        assertThrows(IOException::class.java) {
            settings.checkProviderRoute(request.host, Proxy.NO_PROXY)
        }
        assertThrows(IOException::class.java) {
            settings.checkProviderRoute(request.host, "socks5://127.0.0.1:8899".toProxyOrNull())
        }
    }

    @Test
    fun `broken owner proxy blocks cross host before system selection`() {
        val settings = Settings(providerProxies = mapOf(request.host to "invalid"))
        assertThrows(IOException::class.java) {
            settings.providerRoutes(request.host, URI("https://other.example.test"), systemProxy)
        }
        assertTrue(systemProxy.selected.isEmpty())
    }

    @Test
    fun `legacy bracketed IPv6 and mixed case host keys still enforce the configured route`() {
        val settings = Settings(providerProxies = mapOf("[::1]" to providerProxy, "API.Example.Test" to providerProxy))
        assertEquals("[::1]", settings.proxyKey("::1"))
        assertEquals("API.Example.Test", settings.proxyKey("api.example.test."))
        assertThrows(IOException::class.java) { settings.checkProviderRoute("::1", Proxy.NO_PROXY) }
    }

    private class RecordingProxySelector(private val routes: List<Proxy>) : ProxySelector() {
        val selected = mutableListOf<URI>()
        val failures = mutableListOf<URI>()

        override fun select(uri: URI): List<Proxy> {
            selected += uri
            return routes
        }

        override fun connectFailed(uri: URI, socketAddress: SocketAddress, exception: IOException) {
            failures += uri
        }
    }
}

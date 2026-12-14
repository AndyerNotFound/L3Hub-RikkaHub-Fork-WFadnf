"""Non-compiling regression guards for fail-closed provider proxy routing."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
PROXY = ROOT / "app/src/main/java/me/rerere/rikkahub/data/remote/ProxyConfig.kt"
DATA_SOURCE = ROOT / "app/src/main/java/me/rerere/rikkahub/di/DataSourceModule.kt"
KOTLIN_TEST = ROOT / "app/src/test/java/me/rerere/rikkahub/data/remote/ProviderProxyRoutingTest.kt"


class ProviderProxyRoutingTest(unittest.TestCase):
    def test_explicit_provider_proxy_is_validated_and_returned_as_the_only_route(self):
        source = PROXY.read_text()
        selector = source.split("internal fun selectProxy(", 1)[1]
        provider_route = selector.split("globalProxyUrl.toProxyOrNull()", 1)[0]

        self.assertIn("host in providerProxies", provider_route)
        self.assertIn("providerProxies.getValue(host).toProxyOrNull()", provider_route)
        self.assertIn("throw IllegalStateException", provider_route)
        self.assertIn("return listOf(proxy)", provider_route)
        self.assertNotIn("Proxy.NO_PROXY", provider_route)

    def test_proxy_setting_changes_evict_pooled_direct_connections(self):
        proxy = PROXY.read_text()
        data_source = DATA_SOURCE.read_text()
        snapshot = proxy.split("internal data class ProxySettingsSnapshot(", 1)[1].split("\n)", 1)[0]
        for field in (
            "globalProxy", "providerProxies", "providerProxyUsernames", "providerProxyPasswords"
        ):
            self.assertIn(field, snapshot)
            self.assertIn(f"{field} =", proxy.split("internal fun Settings.proxySettingsSnapshot()", 1)[1])

        client = data_source.split("single<OkHttpClient>", 1)[1]
        self.assertIn("settingsStore.settingsFlow.value.proxySettingsSnapshot()", client)
        self.assertIn("appliedProxySetting.getAndSet(currentProxySetting)", client)
        self.assertIn("client.connectionPool.evictAll()", client)

    def test_provider_proxy_failures_do_not_fall_back_or_notify_the_system_selector(self):
        source = PROXY.read_text()
        notification = source.split("internal fun shouldNotifySystemProxy(", 1)[1].split("\n\n", 1)[0]
        self.assertIn("providerProxies::containsKey", notification)
        self.assertIn("globalProxyUrl.toProxyOrNull() == null", notification)
        connect_failed = source.split("override fun connectFailed", 1)[1].split("\n    }", 1)[0]
        self.assertIn("shouldNotifySystemProxy", connect_failed)

    def test_provider_client_checks_owner_on_each_network_exchange(self):
        source = PROXY.read_text().split("internal fun OkHttpClient.forProviderHost", 1)[1]
        self.assertIn("SettingsProxySelector(store, owner = owner)", source)
        self.assertIn("SettingsProxyAuthenticator(store, owner)", source)
        self.assertIn("checkProviderRoute(owner, chain.connection()?.route()?.proxy)", source)
        self.assertIn("actual != requiredProxy(key)", source)
        self.assertIn("clientForHost = { client.forProviderHost(store, it) }", DATA_SOURCE.read_text())

    def test_ui_explains_fail_closed_behavior_in_all_available_locales(self):
        for path in (ROOT / "app/src/main/res").glob("values*/strings.xml"):
            root = ET.parse(path).getroot()
            values = root.findall("string[@name='setting_provider_proxy_desc']")
            if not values:
                continue
            self.assertEqual(1, len(values), path)
            text = (values[0].text or "").lower()
            self.assertTrue("proxy" in text or "プロキシ" in text or "代理" in text or "وكيل" in text or "프록시" in text or "прокси" in text, path)
            self.assertTrue(any(term in text for term in ("invalid", "block", "fallback", "nicht", "блок", "無効", "차단", "حظر", "阻断", "封鎖")), path)

    def test_kotlin_tests_cover_no_direct_route_invalid_proxy_and_pool_rotation(self):
        source = KOTLIN_TEST.read_text()
        for case in (
            "configured provider proxy is the only route",
            "same host redirects remain on the provider proxy route",
            "invalid or blank provider proxy blocks request instead of falling back",
            "changing provider proxy or credentials changes pool snapshot",
        ):
            self.assertIn(case, source)


if __name__ == "__main__":
    unittest.main()

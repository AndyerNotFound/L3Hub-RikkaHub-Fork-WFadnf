package me.rerere.rikkahub.data.datastore

import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class ProviderCategoryTest {
    @Test
    fun `only official providers and selected gateways are built in`() {
        assertEquals(
            mapOf(ProviderCategory.OFFICIAL to 10, ProviderCategory.AGGREGATOR to 5),
            DEFAULT_PROVIDERS.groupingBy { it.category }.eachCount(),
        )
    }

    @Test
    fun `saved relays keep their settings and are not restored after deletion`() {
        val relay = ProviderSetting.OpenAI(
            id = Uuid.parse("da93779f-3956-48cc-82ef-67bb482eaaf7"),
            name = "Renamed gateway",
            baseUrl = "https://example.com/v1",
        )
        val settings = Settings(providers = listOf(relay)).withBuiltInDefaults()
        val saved = settings.providers.single { it.id == relay.id }
        assertEquals(relay, saved)
        assertEquals(ProviderCategory.THIRD_PARTY, saved.category)
        assertEquals(DEFAULT_PROVIDERS, settings.removeProvider(relay.id).withBuiltInDefaults().providers)
    }

    @Test
    fun `user added provider is custom even when named like a built-in one`() {
        assertEquals(ProviderCategory.CUSTOM, ProviderSetting.OpenAI(name = "OpenAI").category)
    }
}

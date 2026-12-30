package me.rerere.rikkahub.data.datastore

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.model.FloatingBarItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SettingsNormalizationTest {
    @Test
    fun `sub-agent models keep only existing unique models`() {
        val first = Model(modelId = "first", displayName = "First")
        val second = Model(modelId = "second", displayName = "Second")
        val provider = ProviderSetting.OpenAI(
            id = Uuid.random(),
            name = "Provider",
            models = listOf(first, second),
            apiKey = "",
        )
        val missing = Uuid.random()
        val settings = Settings(
            providers = listOf(provider),
            subAgentModelIds = listOf(missing, first.id, second.id, first.id),
        ).normalized()

        assertEquals(listOf(first.id, second.id), settings.subAgentModelIds)
    }

    @Test
    fun `legacy task tree menu entries are removed during normalization`() {
        val display = DisplaySetting(
            floatingBarItems = listOf(FloatingBarItem.TASK_TREE, FloatingBarItem.CHAT),
            fabWheelItems = listOf(FloatingBarItem.TASK_TREE),
        )
        val normalized = Settings(displaySetting = display).normalized().displaySetting

        assertEquals(listOf(FloatingBarItem.CHAT), normalized.floatingBarItems)
        assertTrue(normalized.fabWheelItems.isEmpty())
    }

    @Test
    fun `deleted built-in providers stay deleted after normalization`() {
        val target = DEFAULT_PROVIDERS.first()
        val settings = Settings(providers = emptyList())
            .removeProvider(target.id)
            .normalized()

        assertTrue(settings.providers.none { it.id == target.id })
        assertEquals(setOf(target.id.toString()), settings.deletedBuiltInProviderIds)
    }

    @Test
    fun `restoring a built-in provider clears its deletion record`() {
        val target = DEFAULT_PROVIDERS.first()
        val restored = Settings(providers = emptyList())
            .removeProvider(target.id)
            .restoreProvider(target)
            .normalized()

        assertTrue(restored.providers.any { it.id == target.id })
        assertEquals(emptySet<String>(), restored.deletedBuiltInProviderIds)
    }

}

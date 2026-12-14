package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.availableKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderKeyDraftTest {
    @Test
    fun `editing a disabled key and deleting its neighbour preserves only its own state`() {
        val provider = ProviderSetting.OpenAI(
            apiKey = "one, two\nthree",
            disabledApiKeys = listOf("one", "two"),
            apiKeyLabels = mapOf("one" to "remove", "two" to "keep"),
        )
        val rows = provider.keyDrafts().toMutableList()
        val secondId = rows[1].id
        rows.editKey(1, " replacement ")
        rows.removeAt(0)
        assertEquals(secondId, rows.first().id)
        val result = provider.withKeyDrafts(rows)
        assertEquals("replacement\nthree", result.apiKey)
        assertEquals(listOf("replacement"), result.disabledApiKeys)
        assertEquals(mapOf("replacement" to "keep"), result.apiKeyLabels)
        assertEquals(listOf("three"), result.availableKeys)
        assertEquals("one, two\nthree", provider.apiKey)
    }

    @Test
    fun `pasted keys get separate cards and empty drafts are ignored`() {
        for (provider in listOf(ProviderSetting.OpenAI(), ProviderSetting.Google(), ProviderSetting.Claude())) {
            val rows = provider.keyDrafts().toMutableList()
            rows[0] = rows[0].copy(enabled = false, label = "first")
            rows.editKey(0, "a,b\nc d,a")
            assertEquals(4, rows.map { it.id }.distinct().size)
            assertTrue(rows.drop(1).all { it.enabled && it.label.isEmpty() })
            rows.editKey(0, "")
            val result = provider.withKeyDrafts(rows)
            assertEquals(provider.id, result.id)
            assertEquals(listOf("b", "c", "d"), result.availableKeys)
            assertTrue(result.disabledApiKeys.isEmpty())
            assertTrue(result.apiKeyLabels.isEmpty())
        }
    }
}

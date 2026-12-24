package me.rerere.rikkahub.ui.pages.setting

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderOpenAgwStyleLogicTest {
    @Test
    fun `type tag labels and tones cover every provider family`() {
        val openai = ProviderSetting.OpenAI()
        val google = ProviderSetting.Google()
        val claude = ProviderSetting.Claude()
        val chatgpt = ProviderSetting.ChatGPT()
        val grok = ProviderSetting.Grok()
        val deepseek = ProviderSetting.DeepSeekAccount()

        assertEquals("OpenAI", providerTypeTagLabel(openai))
        assertEquals("Gemini", providerTypeTagLabel(google))
        assertEquals("Claude", providerTypeTagLabel(claude))
        assertEquals("ChatGPT", providerTypeTagLabel(chatgpt))
        assertEquals("Grok", providerTypeTagLabel(grok))
        assertEquals("DeepSeek", providerTypeTagLabel(deepseek))

        assertEquals(ProviderTypeTagTone.OPENAI, providerTypeTagTone(openai))
        assertEquals(ProviderTypeTagTone.OPENAI, providerTypeTagTone(chatgpt))
        assertEquals(ProviderTypeTagTone.GOOGLE, providerTypeTagTone(google))
        assertEquals(ProviderTypeTagTone.CLAUDE, providerTypeTagTone(claude))
        assertEquals(ProviderTypeTagTone.NEUTRAL, providerTypeTagTone(grok))
        assertEquals(ProviderTypeTagTone.NEUTRAL, providerTypeTagTone(deepseek))
    }

    @Test
    fun `responses tag only appears on OpenAI with useResponseApi enabled`() {
        assertTrue(providerUsesResponsesTag(ProviderSetting.OpenAI(useResponseApi = true)))
        assertFalse(providerUsesResponsesTag(ProviderSetting.OpenAI(useResponseApi = false)))
        assertFalse(providerUsesResponsesTag(ProviderSetting.Google()))
        assertFalse(providerUsesResponsesTag(ProviderSetting.Claude()))
    }

    @Test
    fun `model preview truncates to requested count and falls back to display name`() {
        val models = listOf(
            Model(modelId = "gpt-4o", displayName = "GPT-4o"),
            Model(modelId = "", displayName = "Named model"),
            Model(modelId = "o3-mini"),
            Model(modelId = "extra-model"),
        )
        assertEquals("gpt-4o、Named model、o3-mini", modelPreviewNames(models))
        assertEquals("gpt-4o", modelPreviewNames(models, maxItems = 1))
        assertEquals("", modelPreviewNames(emptyList()))
    }
}

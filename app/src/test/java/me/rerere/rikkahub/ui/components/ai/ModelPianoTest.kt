package me.rerere.rikkahub.ui.components.ai

import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelPianoTest {
    @Test
    fun providerColorsDistinguishResponses() {
        val cases = listOf(
            ProviderSetting.OpenAI() to PianoTone.WHITE,
            ProviderSetting.OpenAI(useResponseApi = true) to PianoTone.BLUE,
            ProviderSetting.Google() to PianoTone.GREEN,
            ProviderSetting.Claude() to PianoTone.ORANGE,
        )
        for ((provider, tone) in cases) {
            assertEquals(tone, Model(providerOverwrite = provider).pianoGroups().first().single().tone)
        }
    }

    @Test
    fun orderAndSpacingIgnoreDuplicatesAndEmptyGroups() {
        val groups = Model(
            type = ModelType.OCR,
            inputModalities = listOf(Modality.IMAGE, Modality.TEXT, Modality.IMAGE),
            outputModalities = emptyList(),
            abilities = listOf(ModelAbility.TOOL, ModelAbility.REASONING),
        ).pianoGroups()
        val pair = listOf(PianoTone.WHITE, PianoTone.BLUE)
        assertEquals(
            listOf(emptyList(), listOf(PianoTone.BLACK), pair, emptyList(), pair),
            groups.map { group -> group.map { it.tone } },
        )
        assertEquals(30f, groups.pianoWidth(4f), 0f)
    }

    @Test
    fun singleKeyOnlyShowsAnExplicitLabel() {
        val provider = ProviderSetting.OpenAI(apiKey = "example")
        assertNull(provider.singleKeyLabel())
        assertEquals("Primary", provider.copy(apiKeyLabels = mapOf("example" to "Primary")).singleKeyLabel())
    }

    @Test
    fun gridDetailUsesOnlyProviderAndDistinctGroupLabels() {
        assertEquals("OpenAI · Work", modelCardDetail("OpenAI", "Work"))
        assertEquals("OpenAI", modelCardDetail("OpenAI", "OpenAI"))
        assertEquals("OpenAI", modelCardDetail("OpenAI", null))
        assertEquals("Work", modelCardDetail(null, "Work"))
        assertEquals("", modelCardDetail(null, " "))
    }
}

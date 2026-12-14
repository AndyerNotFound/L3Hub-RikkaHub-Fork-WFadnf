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
    fun inheritedProviderColorsDistinguishProtocols() {
        val cases = listOf(
            ProviderSetting.OpenAI() to PianoTone.WHITE,
            ProviderSetting.OpenAI(useResponseApi = true) to PianoTone.BLUE,
            ProviderSetting.Google() to PianoTone.GREEN,
            ProviderSetting.Claude() to PianoTone.ORANGE,
        )
        for ((provider, tone) in cases) {
            assertEquals(tone, Model().pianoGroups(provider).first().single().tone)
        }
    }

    @Test
    fun inheritedProtocolChangesUpdateAnUnchangedModel() {
        val model = Model()
        val parent = ProviderSetting.OpenAI()
        assertEquals(PianoTone.WHITE, model.pianoGroups(parent).first().single().tone)
        assertEquals(PianoTone.BLUE, model.pianoGroups(parent.copy(useResponseApi = true)).first().single().tone)
    }

    @Test
    fun modelOverrideWinsOverParentProvider() {
        val model = Model(providerOverwrite = ProviderSetting.Claude())
        assertEquals(PianoTone.ORANGE, model.pianoGroups(ProviderSetting.Google()).first().single().tone)
    }

    @Test
    fun accountProvidersDoNotInventAnApiProtocol() {
        val account = ProviderSetting.DeepSeekAccount()
        assertEquals(emptyList<PianoKey>(), Model().pianoGroups(account).first())
        val model = Model(providerOverwrite = account)
        assertEquals(emptyList<PianoKey>(), model.pianoGroups(ProviderSetting.OpenAI()).first())
    }

    @Test
    fun everyModalityHasAnInputAndOutputKey() {
        for (mode in Modality.entries) {
            val groups = Model(inputModalities = listOf(mode), outputModalities = listOf(mode)).pianoGroups()
            assertEquals(groups[2].single(), groups[3].single())
        }
    }

    @Test
    fun modalityOrderAndColorsIgnoreDuplicates() {
        val modes = Modality.entries.reversed() + Modality.AUDIO
        val groups = Model(inputModalities = modes, outputModalities = modes).pianoGroups()
        val expected = listOf(PianoTone.WHITE, PianoTone.BLUE, PianoTone.GREEN, PianoTone.ORANGE)
        assertEquals(expected, groups[2].map { it.tone })
        assertEquals(groups[2], groups[3])
    }

    @Test
    fun removingAModalityRemovesOnlyItsOwnKeys() {
        val modes = listOf(Modality.VIDEO, Modality.AUDIO)
        val model = Model(inputModalities = modes, outputModalities = modes)
        val updated = model.copy(inputModalities = modes - Modality.VIDEO).pianoGroups()
        assertEquals(PianoTone.ORANGE, updated[2].single().tone)
        assertEquals(model.pianoGroups()[3], updated[3])
    }

    @Test
    fun changingModelTypeAndAbilitiesUpdatesKeys() {
        val model = Model(abilities = listOf(ModelAbility.TOOL))
        val before = model.pianoGroups()
        val after = model.copy(type = ModelType.IMAGE, abilities = listOf(ModelAbility.REASONING)).pianoGroups()
        assertEquals(PianoTone.WHITE, before[1].single().tone)
        assertEquals(PianoTone.BLUE, after[1].single().tone)
        assertEquals(PianoTone.BLUE, before[4].single().tone)
        assertEquals(PianoTone.WHITE, after[4].single().tone)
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

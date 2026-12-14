package me.rerere.rikkahub.ui.components.ai

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProviderPianoTest {
    private fun provider(count: Int, enabled: Boolean = true) = ProviderSetting.OpenAI(
        enabled = enabled,
        models = List(count) { Model(modelId = "model-$it") },
    )

    @Test
    fun disabledProvidersDoNotSetScaleOrExceedHalfWidth() {
        val maximum = listOf(provider(20), provider(40), provider(100, false)).maxEnabledModels()
        assertEquals(40, maximum)
        assertEquals(0.25f, modelBandFraction(20, maximum), 0f)
        assertEquals(0.5f, modelBandFraction(40, maximum), 0f)
        assertEquals(0.5f, modelBandFraction(100, maximum), 0f)
    }

    @Test
    fun noEnabledModelsMeansNoBand() {
        val maximum = listOf(provider(0), provider(10, false)).maxEnabledModels()
        assertEquals(0, maximum)
        assertEquals(0f, modelBandFraction(10, maximum), 0f)
        assertEquals(0f, modelBandFraction(0, 10), 0f)
    }

    @Test
    fun pickerStartsCollapsedAndOnlyShowsEnabledProviders() {
        val empty = provider(0)
        val active = provider(1)
        val state = ModelListState(null, listOf(empty, provider(3, false), active), ModelType.CHAT)
        assertEquals(listOf(empty, active), state.filteredProviders)
        state.open()
        assertFalse(state.modelsExpanded)
        state.modelsExpanded = true
        state.close()
        state.open()
        assertFalse(state.modelsExpanded)
    }
}

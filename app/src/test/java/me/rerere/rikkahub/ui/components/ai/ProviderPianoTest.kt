package me.rerere.rikkahub.ui.components.ai

import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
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
    fun pickerStartsWithFiltersClosedAndOnlyShowsEnabledProviders() {
        val empty = provider(0)
        val active = provider(1)
        val state = ModelListState(null, listOf(empty, provider(3, false), active), ModelType.CHAT)
        assertEquals(listOf(empty, active), state.filteredProviders)
        state.open()
        assertFalse(state.filtersOpen)
        state.filtersOpen = true
        state.close()
        state.open()
        assertFalse(state.filtersOpen)
    }

    @Test
    fun providerSelectionIsInclusiveAndClearsKeyScope() {
        val first = provider(1)
        val other = provider(1)
        val providers = listOf(first, other, provider(1, false))
        fun results(filters: ModelFilters) = filters.results(providers, setOf(ModelType.CHAT), "", emptyList()).map { it.second }
        val single = ModelFilters(setOf(first.id))
        assertEquals(listOf(first), results(single))
        assertEquals(listOf(first, other), results(single.toggleProvider(first.id)))
        assertEquals(listOf(first, other), results(single.copy(keyGroup = "group").toggleProvider(first.id)))
    }

    @Test
    fun searchCombinesWithAttributesTypesAndFavorites() {
        val model = Model(
            modelId = "Vision",
            inputModalities = listOf(Modality.IMAGE),
            abilities = listOf(ModelAbility.REASONING, ModelAbility.TOOL),
            contextLength = 128000,
        )
        val other = model.copy(id = Model().id)
        val models = listOf(
            model, other, model.copy(type = ModelType.IMAGE), model.copy(contextLength = 127999),
            model.copy(abilities = listOf(ModelAbility.TOOL)), model.copy(inputModalities = listOf(Modality.TEXT)),
        )
        val source = ProviderSetting.OpenAI(enabled = true, models = models)
        val filters = ModelFilters(
            abilities = model.abilities.toSet(), inputs = setOf(Modality.IMAGE), minimumContext = 128000,
        )
        fun results(f: ModelFilters, query: String) = f.results(
            listOf(source), setOf(ModelType.CHAT), query, listOf(other.id, model.id),
        ).map { it.first }
        assertEquals(listOf(model, other), results(filters, "VISION"))
        assertEquals(listOf(other, model), results(filters.copy(favoritesOnly = true), ""))
        assertEquals(emptyList<Model>(), results(filters, "no-such-model"))
        assertEquals(emptyList<Model>(), results(filters.copy(outputs = setOf(Modality.IMAGE)), ""))
    }
}

package me.rerere.rikkahub.ui.components.ai

import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import kotlin.uuid.Uuid

internal fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value

internal data class ModelFilters(
    val providers: Set<Uuid> = emptySet(),
    val abilities: Set<ModelAbility> = emptySet(),
    val inputs: Set<Modality> = emptySet(),
    val outputs: Set<Modality> = emptySet(),
    val minimumContext: Int = 0,
    val favoritesOnly: Boolean = false,
    val keyGroup: String? = null,
) {
    fun toggleProvider(id: Uuid) = copy(providers = providers.toggled(id), keyGroup = null)

    fun results(
        available: List<ProviderSetting>,
        types: Set<ModelType>,
        query: String,
        favoriteIds: List<Uuid>,
    ): List<Pair<Model, ProviderSetting>> {
        val order = if (favoritesOnly) favoriteIds.withIndex().associate { it.value to it.index } else emptyMap()
        val matches = buildList {
            for (provider in available) {
                if (!provider.enabled || (providers.isNotEmpty() && provider.id !in providers)) continue
                val allNames = query.isBlank() || provider.name.contains(query, ignoreCase = true)
                for (model in provider.models) {
                    if (model.type !in types || (favoritesOnly && model.id !in order)) continue
                    if (keyGroup != null && keyGroup !in model.apiKeys) continue
                    if (model.contextLength < minimumContext || !model.abilities.containsAll(abilities)) continue
                    if (!model.inputModalities.containsAll(inputs) || !model.outputModalities.containsAll(outputs)) continue
                    if (allNames || model.displayName.contains(query, true) || model.modelId.contains(query, true)) {
                        add(model to provider)
                    }
                }
            }
        }
        return if (favoritesOnly) matches.sortedBy { order[it.first.id] } else matches
    }
}

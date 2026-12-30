package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.SlidersHorizontal
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.ui.icons.HeartIcon
import kotlin.uuid.Uuid

@Composable
internal fun ModelPickerTwoPane(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    maximum: Int,
    currentModel: Uuid?,
    selectedModelIds: Set<Uuid>? = null,
    providers: List<ProviderSetting>,
    modelTypes: Set<ModelType>,
    assignments: Map<String, String>,
    favoriteIds: List<Uuid>,
    onSelect: (Model) -> Unit,
    onMultiSelect: ((Set<Uuid>) -> Unit)? = null,
    onToggleFavorite: (Uuid) -> Unit,
    onDismiss: () -> Unit,
    onOpenProvider: (ProviderSetting) -> Unit,
    onEditModel: (Model, ProviderSetting) -> Unit,
    onOpenProviderSettings: () -> Unit,
) {

    val initialProvider = remember(currentModel, providers) {
        providers.firstOrNull { provider -> provider.models.any { it.id == currentModel } }?.id
    }
    var filters by remember(initialProvider) {
        mutableStateOf(ModelFilters(providers = setOfNotNull(initialProvider)))
    }
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    val selectedProvider = providers.firstOrNull { it.id == filters.providers.singleOrNull() }
    val keyGroups = remember(selectedProvider) {
        (selectedProvider as? ProviderSetting.ApiKey)?.keyGroups().orEmpty()
    }
    val models = remember(providers, filters, modelTypes, query, favoriteIds) {
        filters.results(providers, modelTypes, query, favoriteIds)
    }
    val listState = rememberLazyGridState()
    LaunchedEffect(filters, query, currentModel) {
        val index = if (query.isNotEmpty()) 0 else models.indexOfFirst { it.first.id == currentModel }
        listState.scrollToItem(index.coerceAtLeast(0))
    }
    val closeFilters: () -> Unit = { onExpandedChange(false) }
    BackHandler(enabled = expanded, onBack = closeFilters)
    val focus = LocalFocusManager.current
    val spatial = rememberSpatialSpec<Rect>()
    val effects = rememberEffectsSpec<Float>()
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = expanded,
            transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
            label = "Model filters",
        ) { showFilters ->
            val bounds = if (!LocalAnimationsEnabled.current) Modifier else Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState("model.filters"),
                animatedVisibilityScope = this@AnimatedContent,
                boundsTransform = BoundsTransform { _, _ -> spatial },
                resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
                clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(20.dp)),
            )
            if (showFilters) {
                Surface(
                    modifier = Modifier.fillMaxSize().then(bounds),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    ModelFilterPanel(
                        providers = providers,
                        assignments = assignments,
                        maximum = maximum,
                        filters = filters,
                        onChange = { filters = it },
                        count = models.size,
                        onClose = closeFilters,
                        onOpenProvider = onOpenProvider,
                        onOpenProviderSettings = onOpenProviderSettings,
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(50),
                            leadingIcon = { Icon(HugeIcons.Search01, null) },
                            placeholder = { Text(stringResource(R.string.model_list_search), maxLines = 1) },
                            trailingIcon = {
                                if (search.isNotEmpty()) {
                                    IconButton(onClick = { search = "" }) {
                                        Icon(HugeIcons.Cancel01, stringResource(R.string.close))
                                    }
                                }
                            },
                        )
                        Surface(
                            onClick = {
                                focus.clearFocus()
                                onExpandedChange(true)
                            },
                            modifier = Modifier.size(48.dp).then(bounds),
                            shape = RoundedCornerShape(20.dp),
                            color = if (filters == ModelFilters()) MaterialTheme.colorScheme.surfaceContainerHigh
                                else MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(HugeIcons.SlidersHorizontal, stringResource(R.string.model_list_filters))
                            }
                        }
                    }
                    if (keyGroups.isNotEmpty()) {
                        ModelKeyGroupStrip(
                            groups = listOf(ModelKeyGroup(null, stringResource(R.string.model_key_group_all))) + keyGroups,
                            selectedKey = filters.keyGroup,
                            onSelect = { filters = filters.copy(keyGroup = it) },
                            compact = true,
                        )
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(8.dp),
                    ) {
                        if (models.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    stringResource(if (providers.isEmpty()) R.string.model_list_no_providers else R.string.model_list_no_match),
                                    modifier = Modifier.padding(8.dp),
                                )
                                if (selectedProvider != null && selectedProvider.models.none { it.type in modelTypes }) {
                                    TextButton(onClick = { onOpenProvider(selectedProvider) }) {
                                        Text(stringResource(R.string.setting_provider_page_add_model))
                                    }
                                } else if (filters != ModelFilters()) {
                                    TextButton(onClick = { filters = ModelFilters() }) {
                                        Text(stringResource(R.string.model_list_clear_filters))
                                    }
                                }
                            }
                        }
                        items(models, key = { "${it.second.id}:${it.first.id}" }) { (model, provider) ->
                            val selected = if (selectedModelIds != null) {
                                model.id in selectedModelIds
                            } else {
                                model.id == currentModel
                            }
                            val selectedIds = selectedModelIds.orEmpty()
                            ModelItem(
                                model = model,
                                providerSetting = provider,
                                select = selected,
                                onSelect = {
                                    if (onMultiSelect == null) {
                                        onSelect(model)
                                    } else {
                                        onMultiSelect(
                                            if (model.id in selectedIds) {
                                                selectedIds - model.id
                                            } else {
                                                selectedIds + model.id
                                            }
                                        )
                                    }
                                },
                                onDismiss = onDismiss,
                                onLongClick = { onEditModel(model, provider) },
                                modifier = Modifier.animateItem(),
                                tail = {
                                    IconButton(
                                        onClick = { onToggleFavorite(model.id) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            imageVector = HeartIcon,
                                            contentDescription = "${stringResource(R.string.model_list_favorite)} ${model.displayName}",
                                            modifier = Modifier.size(20.dp),
                                            tint = if (model.id in favoriteIds) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

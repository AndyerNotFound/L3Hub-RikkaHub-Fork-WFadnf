package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import me.rerere.hugeicons.stroke.ArrowLeft01
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.utils.compactMagnitude
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.icons.HeartIcon
import java.util.Locale
import kotlin.uuid.Uuid

private const val UNGROUPED_KEY = "__ungrouped"
private const val COMPACT_WIDTH_DP = 360

// 底层始终全宽；模型面板只遮挡 Logo 中线以后的部分，不改变列表的测量和滚动位置。
@Composable
internal fun ModelPickerTwoPane(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    maximum: Int,
    currentModel: Uuid?,
    providers: List<ProviderSetting>,
    modelTypes: Set<ModelType>,
    groups: List<String>,
    assignments: Map<String, String>,
    favoriteIds: List<Uuid>,
    onSelect: (Model) -> Unit,
    onReorderGroups: (List<String>) -> Unit,
    onToggleFavorite: (Uuid) -> Unit,
    onDismiss: () -> Unit,
    onOpenProvider: (ProviderSetting) -> Unit,
    onEditModel: (Model, ProviderSetting) -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    val compact = LocalConfiguration.current.screenWidthDp < COMPACT_WIDTH_DP

    val providersByGroup = remember(providers, assignments) {
        providers.groupBy { provider -> assignments[provider.id.toString()] }
    }
    val orderedGroups = remember(groups, providersByGroup) {
        buildList {
            groups.forEach { name -> if (providersByGroup[name] != null) add(name) }
            providersByGroup.keys
                .filterNotNull()
                .filterNot { it in groups }
                .sorted()
                .forEach { name -> if (name !in this) add(name) }
        }
    }
    // favoriteIds 来自 settings.favoriteModels，保留着用户收藏出来的顺序，别再按供应商顺序重排
    // 直接带出各自的供应商：同一个模型 id 可能挂在多个供应商下，收藏视图不能事后反查
    val favoriteModels = remember(providers, favoriteIds, modelTypes) {
        val order = favoriteIds.withIndex().associate { (index, id) -> id to index }
        providers.flatMap { provider ->
            provider.models
                .filter { it.type in modelTypes && it.id in favoriteIds }
                .map { model -> model to provider }
        }.sortedBy { (model, _) -> order[model.id] ?: Int.MAX_VALUE }
    }

    val initialProvider = remember(currentModel, providers) {
        providers.firstOrNull { provider -> provider.models.any { it.id == currentModel } }?.id
    }
    var selectedProviderId by remember(initialProvider) { mutableStateOf(initialProvider) }
    var showFavorites by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var reorderDialog by remember { mutableStateOf(false) }
    val query = search.trim()
    var focusSearch by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val closeModels = { onExpandedChange(false) }
    BackHandler(enabled = expanded, onBack = closeModels)

    val selectedProvider = providers.firstOrNull { it.id == selectedProviderId }
    // 供应商有多把 Key 时，右栏顶部再给一条分组条：同一个模型可能按 Key 分组各存了一条
    val allKeysLabel = stringResource(R.string.model_key_group_all)
    val keyGroups = remember(selectedProvider) {
        (selectedProvider as? ProviderSetting.ApiKey)?.keyGroups().orEmpty()
    }
    var keyFilter by remember(selectedProviderId) { mutableStateOf<String?>(null) }
    // 搜索和收藏是跨供应商的视图，分组条只管当前供应商的模型
    val showKeyGroups = keyGroups.isNotEmpty() && query.isBlank() && !showFavorites
    // remember 委托出来的属性不能智能转换，先取成局部值给下面的过滤用
    val selectedKey = keyFilter
    val models = remember(
        query,
        showFavorites,
        selectedProvider,
        providers,
        modelTypes,
        favoriteModels,
        keyFilter,
    ) {
        when {
            // 命中供应商时连同它的所有模型一起列出，命中模型名时只列该模型
            query.isNotBlank() -> providers.flatMap { provider ->
                val providerMatched = provider.name.contains(query, true)
                provider.models
                    .filter { model ->
                        model.type in modelTypes && (
                            providerMatched ||
                                model.displayName.contains(query, true) ||
                                model.modelId.contains(query, true)
                            )
                    }
                    .map { model -> model to provider }
            }

            showFavorites -> favoriteModels

            selectedProvider != null -> selectedProvider.models
                .filter { it.type in modelTypes }
                .filter { model -> selectedKey == null || selectedKey in model.apiKeys }
                .map { model -> model to selectedProvider }

            else -> emptyList()
        }
    }

    // 取消掉最后一个收藏时收藏入口会消失，继续停在收藏视图就成了一片空白，回到供应商视图
    LaunchedEffect(favoriteModels.isEmpty()) {
        if (favoriteModels.isEmpty()) showFavorites = false
    }

    val listState = rememberLazyListState()
    // 只在切换供应商、切分组、切回收藏时定位，收藏切换会重算 models，跟着跳会打断操作
    LaunchedEffect(expanded, selectedProviderId, showFavorites, keyFilter, query) {
        if (!expanded) return@LaunchedEffect
        val selectedIndex = if (query.isNotBlank()) 0 else models.indexOfFirst { it.first.id == currentModel }
        // 换供应商时列表偏移还留在上一家，没命中就回到顶部
        listState.scrollToItem(if (selectedIndex >= 0) selectedIndex else 0)
    }

    var drag by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 64.dp.toPx() }
    val dragState = rememberDraggableState { delta -> drag = (drag + delta).coerceAtLeast(0f) }
    Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
        ProviderBrowser(
            maximum = maximum,
            providersByGroup = providersByGroup,
            orderedGroups = orderedGroups,
            showFavoritesEntry = favoriteModels.isNotEmpty(),
            showFavorites = expanded && showFavorites,
            selectedProviderId = if (expanded) selectedProviderId else initialProvider,
            onSearch = {
                showFavorites = false
                search = ""
                selectedProviderId = initialProvider ?: providers.firstOrNull()?.id
                keyFilter = null
                focusSearch = true
                onExpandedChange(true)
            },
            onSelectFavorites = {
                search = ""
                focusSearch = false
                showFavorites = true
                onExpandedChange(true)
            },
            onSelectProvider = { provider ->
                val collapse = expanded && !showFavorites && provider.id == selectedProviderId && query.isBlank()
                showFavorites = false
                focusSearch = false
                search = ""
                keyFilter = null
                selectedProviderId = provider.id
                onExpandedChange(!collapse)
            },
            onOpenProvider = onOpenProvider,
            onReorderGroups = { reorderDialog = true },
            onOpenProviderSettings = onOpenProviderSettings,
        )
        AnimatedVisibility(
            visible = expanded,
            modifier = Modifier.padding(start = ProviderLogoSize / 2).fillMaxSize().clipToBounds(),
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
        ) {
            LaunchedEffect(focusSearch) {
                if (focusSearch) {
                    focusRequester.requestFocus()
                    focusSearch = false
                }
            }
            Surface(
                modifier = Modifier.fillMaxSize().draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    onDragStarted = { drag = 0f },
                    onDragStopped = { velocity ->
                        if (drag >= threshold || velocity > threshold * 12) closeModels()
                    },
                ),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(50),
                        leadingIcon = {
                            IconButton(onClick = closeModels) {
                                Icon(HugeIcons.ArrowLeft01, stringResource(R.string.back))
                            }
                        },
                        trailingIcon = {
                            if (search.isNotEmpty()) {
                                IconButton(
                                    onClick = { search = "" },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.Cancel01,
                                        contentDescription = stringResource(R.string.close),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.model_list_search),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                    )
                    if (showKeyGroups) {
                        ModelKeyGroupStrip(
                            groups = listOf(ModelKeyGroup(key = null, name = allKeysLabel)) + keyGroups,
                            selectedKey = keyFilter,
                            onSelect = { key -> keyFilter = key },
                            modifier = Modifier.padding(top = 2.dp),
                            compact = true,
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                    ) {
                        if (providers.isEmpty()) {
                            item(key = "empty_providers") {
                                Text(
                                    text = stringResource(R.string.model_list_no_providers),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(8.dp),
                                )
                            }
                        } else if (models.isEmpty() && query.isBlank() && selectedProvider != null) {
                            item(key = "empty_group") {
                                TextButton(onClick = { onOpenProvider(selectedProvider) }) {
                                    Text(stringResource(R.string.setting_provider_page_add_model))
                                }
                            }
                        } else if (query.isNotBlank() && models.isEmpty()) {
                            item(key = "empty_search") {
                                Text(
                                    text = stringResource(R.string.model_list_no_match),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(8.dp),
                                )
                            }
                        }
                        items(models, key = { "${it.second.id}:${it.first.id}" }) { (model, provider) ->
                            ModelItem(
                                model = model,
                                providerSetting = provider,
                                select = model.id == currentModel,
                                onSelect = { onSelect(model) },
                                onDismiss = onDismiss,
                                compact = compact,
                                onLongClick = { onEditModel(model, provider) },
                                // 这层列表每次切换都是整批 key 换掉，条目动画留不下能看的东西，
                                // 反而会把上一批卡片留在绘制层里（不吃触摸、不跟滚动，看着像两层列表）
                                // 搜索结果把多个供应商拍平了，卡片上得带上供应商名才分得清
                                subtitle = contextWatermark(model, provider.name.takeIf { query.isNotBlank() || showFavorites }),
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

    if (reorderDialog) {
        GroupOrderDialog(
            groups = orderedGroups,
            onDismiss = { reorderDialog = false },
            onConfirm = { ordered ->
                // ordered 里只有挂了供应商的分组，剩下还留在设置里的空分组补到末尾，别在排序时被删掉
                onReorderGroups(ordered + groups.filterNot { it in ordered })
                reorderDialog = false
            },
        )
    }
}

@Composable
private fun ProviderBrowser(
    maximum: Int,
    onSearch: () -> Unit,
    providersByGroup: Map<String?, List<ProviderSetting>>,
    orderedGroups: List<String>,
    showFavoritesEntry: Boolean,
    showFavorites: Boolean,
    selectedProviderId: Uuid?,
    onSelectFavorites: () -> Unit,
    onSelectProvider: (ProviderSetting) -> Unit,
    onOpenProvider: (ProviderSetting) -> Unit,
    onReorderGroups: () -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    val collapsedGroups = remember { mutableStateMapOf<String, Boolean>() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onSearch, modifier = Modifier.weight(1f)) {
                Icon(HugeIcons.Search01, null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.model_list_search), modifier = Modifier.padding(start = 6.dp))
            }
            if (showFavoritesEntry) {
                IconButton(onClick = onSelectFavorites) {
                    Icon(HeartIcon, stringResource(R.string.model_list_favorite))
                }
            }
            IconButton(onClick = onOpenProviderSettings) {
                Icon(HugeIcons.Settings02, stringResource(R.string.setting_provider_page_title))
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
        ) {
            if (providersByGroup.isEmpty()) {
                item { Text(stringResource(R.string.model_list_no_providers)) }
            }
            val sections = buildList<String?> {
                addAll(orderedGroups)
                if (null in providersByGroup) add(null)
            }
            sections.forEach { group ->
                val key = if (group == null) UNGROUPED_KEY else "named:$group"
                if (sections.size > 1) {
                    item(key = "group:$key") {
                        val collapsed = collapsedGroups[key] == true
                        GroupLabel(
                            text = group ?: stringResource(R.string.setting_provider_group_none),
                            selected = false,
                            collapsed = collapsed,
                            onClick = { collapsedGroups[key] = !collapsed },
                            onLongClick = if (group != null && orderedGroups.size > 1) onReorderGroups else null,
                        )
                    }
                }
                if (sections.size == 1 || collapsedGroups[key] != true) {
                    items(providersByGroup[group].orEmpty(), key = { it.id }) { provider ->
                        ProviderPianoCard(
                            provider = provider,
                            group = group,
                            maximum = maximum,
                            selected = !showFavorites && provider.id == selectedProviderId,
                            onClick = { onSelectProvider(provider) },
                            onLongClick = { onOpenProvider(provider) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(
    text: String,
    selected: Boolean,
    collapsed: Boolean?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (collapsed != null) {
            Icon(
                imageVector = if (collapsed) HugeIcons.ArrowRight01 else HugeIcons.ArrowDown01,
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GroupOrderDialog(
    groups: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var order by remember(groups) { mutableStateOf(groups) }
    AnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_list_reorder_groups)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                order.forEachIndexed { index, name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    order = order.toMutableList().apply { add(index - 1, removeAt(index)) }
                                }
                            },
                            enabled = index > 0,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(HugeIcons.ArrowUp01, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                if (index < order.lastIndex) {
                                    order = order.toMutableList().apply { add(index + 1, removeAt(index)) }
                                }
                            },
                            enabled = index < order.lastIndex,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(HugeIcons.ArrowDown01, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(order) }) {
                Text(stringResource(R.string.common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.chat_page_cancel))
            }
        },
    )
}

@Composable
private fun ContextWatermark(model: Model, providerName: String?) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val maxTokens = model.maxContextTokens?.takeIf { it > 0 }
    val parts = buildList {
        providerName?.let { add(it) }
        maxTokens?.let { add("MAX ${formatTokens(it, binaryUnits)}") }
    }
    if (parts.isEmpty()) return
    Text(
        text = parts.joinToString(" · "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun contextWatermark(model: Model, providerName: String?): (@Composable () -> Unit)? =
    if (providerName != null || model.maxContextTokens?.takeIf { it > 0 } != null) {
        { ContextWatermark(model = model, providerName = providerName) }
    } else {
        null
    }

private fun formatTokens(value: Int?, binary: Boolean): String {
    if (value == null) return "-"
    val (scaled, unit) = compactMagnitude(value.toLong(), binary) ?: return value.toString()
    return String.format(Locale.ROOT, "%.1f%s", scaled, unit)
}

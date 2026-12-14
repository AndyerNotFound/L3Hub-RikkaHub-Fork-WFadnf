package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FloatingToolbarDefaults.ScreenOffset
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.availableKeys
import me.rerere.ai.provider.filterByKeywords
import me.rerere.ai.registry.ModelRegistry
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ai.ExtensionEmptyState
import me.rerere.rikkahub.ui.components.ai.ModelKeyGroup
import me.rerere.rikkahub.ui.components.ai.ModelPianoCard
import me.rerere.rikkahub.ui.components.ai.ProviderGroupHeader
import me.rerere.rikkahub.ui.components.ai.accountGroupLabel
import me.rerere.rikkahub.ui.components.ai.accountGroups
import me.rerere.rikkahub.ui.components.ai.availableAccountIds
import me.rerere.rikkahub.ui.components.ai.belongsToAccountGroup
import me.rerere.rikkahub.ui.components.ai.belongsToKeyGroup
import me.rerere.rikkahub.ui.components.ai.keyGroupLabel
import me.rerere.rikkahub.ui.components.ai.keyGroups
import me.rerere.rikkahub.ui.components.ai.singleKeyLabel
import me.rerere.rikkahub.ui.components.ui.longPressReorder
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapseHorizontal
import me.rerere.rikkahub.ui.style.DropdownMenu
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.components.SaltModalSheet
import org.koin.compose.koinInject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ScrollMoveMode
import sh.calvin.reorderable.rememberReorderableLazyGridState

// 提供商模型列表：分组、远端模型拉取、模型选择抽屉

@Composable
internal fun ModelList(
    providerSetting: ProviderSetting,
    onUpdateProvider: (ProviderSetting) -> Unit,
) {
    val providerManager = koinInject<ProviderManager>()
    // 增删、排序已添加的模型不影响远端列表，去掉 models 再作为 key，避免每次编辑都重新请求
    val listKey = remember(providerSetting) { providerSetting.copyProvider(models = emptyList()) }
    val apiKeySetting = listKey as? ProviderSetting.ApiKey
    val availableKeys = remember(listKey) { apiKeySetting?.availableKeys.orEmpty() }
    val accountSetting = listKey as? ProviderSetting.DeepSeekAccount
    val accountGroups = remember(listKey) { accountSetting?.accountGroups().orEmpty() }
    val availableAccountIds = remember(listKey) { accountSetting?.availableAccountIds().orEmpty() }
    val allAccountsName = stringResource(R.string.model_account_group_all)
    val missingAccountName = stringResource(R.string.model_account_group_missing)
    val accountNames = remember(accountGroups) {
        accountGroups
            .mapNotNull { group ->
                group.key?.let { key -> runCatching { Uuid.parse(key) }.getOrNull() }?.let { it to group.name }
            }
            .toMap()
    }
    val allKeysName = stringResource(R.string.model_key_group_all)
    val missingName = stringResource(R.string.model_key_group_missing)
    val keyGroups = remember(listKey) { apiKeySetting?.keyGroups().orEmpty() }
    // 多 Key 与多账号不会同时成立（账号类提供商没有 Key），谁有分组就按谁分
    val groups = if (keyGroups.isNotEmpty()) keyGroups else accountGroups
    val allGroupName = if (keyGroups.isNotEmpty()) allKeysName else allAccountsName
    val targets = if (groups.isEmpty()) emptyList() else groups + ModelKeyGroup(null, allGroupName)
    val sections = remember(providerSetting.models, groups, allGroupName, availableKeys, availableAccountIds) {
        targets.ifEmpty { listOf(ModelKeyGroup(null, allGroupName)) }.map { group ->
            when {
                groups.isEmpty() -> providerSetting.models
                keyGroups.isNotEmpty() -> providerSetting.models.filter { it.belongsToKeyGroup(group.key, availableKeys) }
                else -> providerSetting.models.filter { it.belongsToAccountGroup(group.key, availableAccountIds) }
            }
        }
    }
    // 只保存序号，避免把明文 Key 写进 SavedState 或 LazyGrid 的条目标识。
    var collapsed by rememberSaveable(listKey.id, groups) { mutableStateOf(emptyList<Int>()) }
    var targetIndex by remember(groups) { mutableIntStateOf(groups.size) }
    val target = targets.getOrNull(targetIndex)
    val targetAccountId = accountGroups.getOrNull(targetIndex)?.key?.let { Uuid.parse(it) }
    fun revealGroup(index: Int) {
        if (index in collapsed) collapsed = collapsed - index
    }

    var refreshCount by remember { mutableIntStateOf(0) }
    // 每把 Key、每份登录各拉一份，某一组失败不影响其他组。
    val remoteModels by produceState(RemoteModelPages(), listKey, refreshCount) {
        value = RemoteModelPages(
            value.pages.mapValues { (_, page) -> page.copy(loading = true, error = null) }
        )
        value = RemoteModelPages(
            fetchRemoteModelPages(providerManager, listKey, availableKeys, availableAccountIds)
        )
    }

    var editor by remember(providerSetting.id) { mutableStateOf<ModelEditorSession?>(null) }
    ModelEditorSheet(editor)
    var expanded by rememberSaveable { mutableStateOf(true) }
    val lazyGridState = rememberLazyGridState()
    val reorderableLazyGridState = rememberReorderableLazyGridState(
        lazyGridState = lazyGridState,
        scrollMoveMode = ScrollMoveMode.INSERT,
    ) { from, to ->
        // 同一模型可以在多组出现。只在组内拖排，不把标题或其他组的下标当成模型下标。
        val source = from.key as? String ?: return@rememberReorderableLazyGridState
        val targetKey = to.key as? String ?: return@rememberReorderableLazyGridState
        if (source.substringBefore(':') != targetKey.substringBefore(':')) return@rememberReorderableLazyGridState
        val sourceId = source.substringAfter(':')
        val targetId = targetKey.substringAfter(':')
        val fromIndex = providerSetting.models.indexOfFirst { it.id.toString() == sourceId }
        val toIndex = providerSetting.models.indexOfFirst { it.id.toString() == targetId }
        if (fromIndex >= 0 && toIndex >= 0) onUpdateProvider(providerSetting.moveMove(fromIndex, toIndex))
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (providerSetting.models.isEmpty() && groups.isEmpty()) {
            ExtensionEmptyState(
                message = stringResource(R.string.setting_provider_page_no_models),
                description = stringResource(R.string.setting_provider_page_add_models_hint),
                icon = HugeIcons.Package01,
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .floatingToolbarVerticalNestedScroll(
                        expanded = expanded,
                        onExpand = { expanded = true },
                        onCollapse = { expanded = false },
                    ),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 128.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                state = lazyGridState,
            ) {
                sections.forEachIndexed { index, models ->
                    val group = targets.getOrNull(index)
                    if (group != null) {
                        item(key = "header:$index", span = { GridItemSpan(maxLineSpan) }) {
                            ProviderGroupHeader(
                                name = group.name,
                                count = models.size,
                                collapsed = index in collapsed,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { collapsed = if (index in collapsed) collapsed - index else collapsed + index },
                            )
                        }
                        if (index in collapsed) return@forEachIndexed
                        if (models.isEmpty()) {
                            item(key = "empty:$index", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    stringResource(R.string.model_key_group_empty),
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(models, key = { "$index:${it.id}" }) { item ->
                        ReorderableItem(
                            state = reorderableLazyGridState,
                            key = "$index:${item.id}",
                        ) { isDragging ->
                            ModelCard(
                                model = item,
                                provider = providerSetting,
                                keyGroupLabel = item.keyGroupLabel(providerSetting, allKeysName, missingName)
                                    ?: item.accountGroupLabel(
                                        provider = providerSetting,
                                        availableAccountIds = availableAccountIds,
                                        groupNames = accountNames,
                                        allAccountsName = allAccountsName,
                                        missingName = missingAccountName,
                                    ),
                                onDelete = { onUpdateProvider(providerSetting.delModel(item)) },
                                onOpenEditor = {
                                    editor = ModelEditorSession(providerSetting.id, item.id.toString())
                                },
                                modifier = longPressReorder(isDragging),
                            )
                        }
                    }
                }
            }
        }

        HorizontalFloatingToolbar(
            expanded = expanded,
            colors = CustomColors.floatingToolbarColors,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = -ScreenOffset)
                .height(64.dp),
        ) {
            // M3 无 leadingContent 时 balanced padding 公式会把高度撑爆，钉死 64dp 并关掉内部补偿
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                AddModelButton(
                    remoteModels = remoteModels.of(target?.key),
                    mergedCount = remoteModels.of(null).models.size,
                    targets = targets,
                    onTargetChange = {
                        revealGroup(it)
                        targetIndex = it
                    },
                    groupKey = keyGroups.getOrNull(targetIndex)?.key,
                    groupAccountId = targetAccountId,
                    groupName = target?.name ?: listKey.singleKeyLabel(),
                    onRefresh = { refreshCount++ },
                    selectedModels = sections[targetIndex],
                    expanded = expanded,
                    parentProvider = providerSetting,
                    onUpdateProvider = onUpdateProvider,
                    onOpenEditor = { index ->
                        revealGroup(index)
                        editor = ModelEditorSession(
                            providerId = providerSetting.id,
                            keyIndex = index.takeIf { it in keyGroups.indices },
                            accountId = accountGroups.getOrNull(index)?.key,
                        )
                    },
                )
            }
        }
    }
}

/** 提供商远端的可用模型列表，[error] 不为空时 [models] 是上次成功拿到的结果 */
private data class RemoteModels(
    val models: List<Model> = emptyList(),
    val loading: Boolean = false,
    val error: Throwable? = null,
)

/**
 * 按 Key / 账号分开的远端模型，键为 null 的那份是全部合并结果。
 *
 * 每个 Key、每份登录开通的模型可能不同，合并之后就分不清某个模型能不能用某一份凭据请求，
 * 所以拉取和展示都按分组分开。
 */
private data class RemoteModelPages(
    val pages: Map<String?, RemoteModels> = emptyMap(),
) {
    fun of(key: String?): RemoteModels = pages[key] ?: RemoteModels(loading = pages.isEmpty())
}

/**
 * 每把 Key、每一份登录各拉一份远端模型。
 *
 * 只有一份凭据时只需要一份；多份时同时拉，全部页用手上这几份去重合并，
 * 只有全都失败才算读不到，否则错误会被空列表吃掉。
 *
 * 账号型提供商按账号拉：平台给不同账号开的模型可能不一样，合并成一份会让某一组出现
 * 这个账号根本用不了的模型。
 */
private suspend fun fetchRemoteModelPages(
    providerManager: ProviderManager,
    setting: ProviderSetting,
    keys: List<String>,
    accountIds: List<Uuid>,
): Map<String?, RemoteModels> = coroutineScope {
    suspend fun fetch(key: String? = null, accountId: Uuid? = null): RemoteModels {
        val keySetting = if (key != null && setting is ProviderSetting.ApiKey) {
            setting.withApiKey(key)
        } else {
            setting
        }
        return try {
            val provider = providerManager.getProviderByType(keySetting)
            val models = if (accountId != null) {
                provider.listModelsForAccount(keySetting, accountId)
            } else {
                provider.listModels(keySetting)
            }
            RemoteModels(models = models.sortedBy { it.modelId })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            RemoteModels(error = e)
        }
    }

    when {
        accountIds.size > 1 -> {
            val perAccount = accountIds
                .map { id -> async { id.toString() to fetch(accountId = id) } }
                .awaitAll()
                .toMap()
            val merged = perAccount.values.flatMap { it.models }.distinctBy { it.modelId }.sortedBy { it.modelId }
            val errors = perAccount.values.mapNotNull { it.error }
            mapOf(
                null to RemoteModels(
                    models = merged,
                    error = if (merged.isEmpty()) errors.firstOrNull() else null,
                )
            ) + perAccount
        }

        keys.size <= 1 -> mapOf(null to fetch(null))

        else -> {
            val perKey = keys.map { key -> async { key to fetch(key) } }.awaitAll().toMap()
            val merged = perKey.values.flatMap { it.models }.distinctBy { it.modelId }.sortedBy { it.modelId }
            val errors = perKey.values.mapNotNull { it.error }
            mapOf(
                null to RemoteModels(
                    models = merged,
                    error = if (merged.isEmpty()) errors.firstOrNull() else null,
                )
            ) + perKey
        }
    }
}

@Composable
private fun AddModelButton(
    remoteModels: RemoteModels,
    mergedCount: Int,
    targets: List<ModelKeyGroup>,
    onTargetChange: (Int) -> Unit,
    groupKey: String?,
    groupAccountId: Uuid?,
    groupName: String?,
    onRefresh: () -> Unit,
    selectedModels: List<Model>,
    expanded: Boolean,
    parentProvider: ProviderSetting,
    onUpdateProvider: (ProviderSetting) -> Unit,
    onOpenEditor: (Int) -> Unit,
) {
    var showModal by remember(targets) { mutableStateOf(false) }
    // 账号 ID 和 Key 分开传；全部组不绑定，沿用提供商的顺序路由。
    fun Model.forTarget() = copy(
        apiKeys = listOfNotNull(groupKey),
        accountIds = listOfNotNull(groupAccountId),
        inputModalities = ModelRegistry.MODEL_INPUT_MODALITIES.getData(modelId),
        outputModalities = ModelRegistry.MODEL_OUTPUT_MODALITIES.getData(modelId),
        abilities = ModelRegistry.MODEL_ABILITIES.getData(modelId),
    )

    ModelPicker(
        provider = parentProvider,
        visible = showModal,
        onDismiss = { showModal = false },
        remoteModels = remoteModels,
        groupName = groupName,
        onRefresh = onRefresh,
        selectedModels = selectedModels,
        onModelSelected = { onUpdateProvider(parentProvider.addCatalogModel(it.forTarget())) },
        onModelDeselected = { onUpdateProvider(parentProvider.delModel(it)) },
        onAllModelSelected = { filtered ->
            // 与单选使用同一份组内成员判断，避免把多组共享的模型再添加一遍。
            val selectedIds = selectedModels.mapTo(mutableSetOf()) { it.modelId }
            onUpdateProvider(filtered.fold(parentProvider) { provider, model ->
                if (model.modelId in selectedIds) provider else provider.addCatalogModel(model.forTarget())
            })
        },
        onAllModelDeselected = { filteredModels ->
            // 按 id 删：本组的模型和别的分组里的同名模型不是同一条
            val removed = selectedModels.filter { model ->
                filteredModels.any { it.modelId == model.modelId }
            }
            onUpdateProvider(
                parentProvider.copyProvider(
                    models = parentProvider.models.filterNot { model ->
                        removed.any { it.id == model.id }
                    }
                )
            )
        }
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelTargetMenu(targets, onSelect = { index ->
            onTargetChange(index)
            showModal = true
        }) { choose ->
            BadgedBox(badge = { if (mergedCount > 0) Badge { Text(mergedCount.toString()) } }) {
                IconButton(onClick = choose) {
                    Icon(HugeIcons.Package01, stringResource(R.string.setting_provider_page_avaliable_models))
                }
            }
        }
        ModelTargetMenu(targets, onSelect = onOpenEditor) { choose ->
            Button(onClick = choose) {
                Icon(HugeIcons.Add01, stringResource(R.string.setting_provider_page_add_model))
                MotionExpandCollapseHorizontal(visible = expanded) {
                    Row {
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.setting_provider_page_add_new_model))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelTargetMenu(
    targets: List<ModelKeyGroup>,
    onSelect: (Int) -> Unit,
    button: @Composable (onClick: () -> Unit) -> Unit,
) {
    var expanded by remember(targets) { mutableStateOf(false) }
    Box {
        button { if (targets.isEmpty()) onSelect(0) else expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            targets.forEachIndexed { index, target ->
                DropdownMenuItem(
                    text = { Text(target.name) },
                    onClick = {
                        expanded = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}

@Composable
private fun ModelPicker(
    provider: ProviderSetting,
    visible: Boolean,
    onDismiss: () -> Unit,
    remoteModels: RemoteModels,
    groupName: String?,
    onRefresh: () -> Unit,
    selectedModels: List<Model>,
    onModelSelected: (Model) -> Unit,
    onModelDeselected: (Model) -> Unit,
    onAllModelSelected: (List<Model>) -> Unit,
    onAllModelDeselected: (List<Model>) -> Unit
) {
    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.model_list_select_model),
    ) {
        var filterText by remember { mutableStateOf("") }
        val filteredModels = remoteModels.models.filterByKeywords(filterText)
        val loading = remoteModels.loading
        val refreshError = remoteModels.error
        val hasModels = remoteModels.models.isNotEmpty()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(8.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 标题栏和添加所有按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.setting_provider_page_avaliable_models),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )

                // 拉取期间按钮置灰，进度由标题下的那条进度条给出
                IconButton(
                    onClick = onRefresh,
                    enabled = !loading,
                ) {
                    Icon(
                        imageVector = HugeIcons.Refresh01,
                        contentDescription = stringResource(R.string.setting_provider_page_models_refresh),
                    )
                }

                // 一个模型都没拿到时，全选没有意义
                if (hasModels) {
                    val unselectedCount = filteredModels.count { model ->
                        selectedModels.none { it.modelId == model.modelId }
                    }

                    TextButton(
                        onClick = {
                            if (unselectedCount > 0) {
                                onAllModelSelected(filteredModels)
                            } else {
                                onAllModelDeselected(filteredModels)
                            }
                        },
                    ) {
                        Text(
                            if (unselectedCount > 0) stringResource(
                                R.string.setting_provider_page_select_all,
                                unselectedCount
                            ) else stringResource(R.string.setting_provider_page_deselect_models)
                        )
                    }
                }
            }

            // 从哪个分组打开的：这一份远端列表只对当前组的 Key / 账号有效
            if (groupName != null) {
                Text(
                    text = groupName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            // 拉取期间标题下面一直有一条进度条，首次加载时下面还有整块加载态
            if (loading) {
                LinearWavyProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when {
                    // 还没有任何结果：给一块明确的加载态，别让抽屉看起来是空的
                    loading && !hasModels -> RemoteModelsLoading()

                    // 一个模型都读不到：说清原因，留一个重试入口
                    refreshError != null && !hasModels -> RemoteModelsError(
                        error = refreshError,
                        onRetry = onRefresh,
                    )

                    else -> Column(modifier = Modifier.fillMaxSize()) {
                        // 刷新失败但手上还有上次的结果：列表照旧显示，错误收在上方
                        if (refreshError != null) {
                            RemoteModelsErrorBanner(error = refreshError)
                        }

                        if (filteredModels.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(
                                        if (filterText.isBlank()) {
                                            R.string.setting_provider_page_models_empty
                                        } else {
                                            R.string.model_list_no_match
                                        }
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(8.dp),
                            ) {
                                items(filteredModels) { it ->
                                    val modelMeta = remember(it) {
                                        it.copy(
                                            inputModalities = ModelRegistry.MODEL_INPUT_MODALITIES.getData(it.modelId),
                                            outputModalities = ModelRegistry.MODEL_OUTPUT_MODALITIES.getData(it.modelId),
                                            abilities = ModelRegistry.MODEL_ABILITIES.getData(it.modelId),
                                        )
                                    }
                                    val existing = selectedModels.firstOrNull { model -> model.modelId == it.modelId }
                                    ModelPianoCard(
                                        model = existing ?: modelMeta,
                                        provider = provider,
                                        title = it.modelId,
                                        groupName = groupName,
                                        selected = existing != null,
                                        background = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        FilledTonalIconToggleButton(
                                            checked = existing != null,
                                            onCheckedChange = { checked ->
                                                if (checked) onModelSelected(it)
                                                else if (existing != null) onModelDeselected(existing)
                                            },
                                        ) {
                                            Icon(
                                                if (existing != null) HugeIcons.Tick01 else HugeIcons.Add01,
                                                stringResource(if (existing != null) R.string.delete else R.string.setting_provider_page_add_model),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 没有模型可筛的时候不摆筛选框
            if (hasModels) {
                OutlinedTextField(
                    value = filterText,
                    onValueChange = {
                        filterText = it
                    },
                    label = { Text(stringResource(R.string.setting_provider_page_filter_placeholder)) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(stringResource(R.string.setting_provider_page_filter_example))
                    },
                )
            }
        }
    }
}

// 首次打开抽屉、还没有任何结果时的整块加载态
@Composable
private fun RemoteModelsLoading(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        ContainedLoadingIndicator(modifier = Modifier.size(48.dp))
        Text(
            text = stringResource(R.string.setting_provider_page_models_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// 一个模型都读不到：原因和重试都摆出来，别留一个空白抽屉
@Composable
private fun RemoteModelsError(
    error: Throwable,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(MaterialTheme.colorScheme.errorContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = HugeIcons.Alert01,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(32.dp),
            )
        }
        Text(
            text = stringResource(R.string.setting_provider_page_models_failed),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = error.displayMessage(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        FilledTonalButton(onClick = onRetry) {
            Icon(
                imageVector = HugeIcons.Refresh01,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.setting_provider_page_models_retry))
        }
    }
}

// 刷新失败、手上还有上次的结果：只在列表上方提示，不挡住选择
@Composable
private fun RemoteModelsErrorBanner(
    error: Throwable,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_provider_page_models_failed),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = error.displayMessage(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// 网络异常的 message 常常是空的，退回到异常类名，界面上至少有一行字
private fun Throwable.displayMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

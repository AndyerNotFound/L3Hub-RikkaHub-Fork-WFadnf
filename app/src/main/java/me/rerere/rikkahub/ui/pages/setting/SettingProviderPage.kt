package me.rerere.rikkahub.ui.pages.setting

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import me.rerere.rikkahub.utils.plus
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.lockState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Camera01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Search01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.DEFAULT_PROVIDERS
import me.rerere.rikkahub.data.datastore.removeProvider
import me.rerere.rikkahub.data.ai.formatGuardTime
import me.rerere.rikkahub.data.datastore.restoreProvider
import me.rerere.rikkahub.data.remote.proxyHost
import me.rerere.rikkahub.data.remote.proxyKey
import me.rerere.rikkahub.data.datastore.ProviderCategory
import me.rerere.rikkahub.data.datastore.RECOMMENDED_PROVIDERS
import me.rerere.rikkahub.data.datastore.category
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ai.ProviderGroupHeader
import me.rerere.rikkahub.ui.components.ai.ProviderPianoCard
import me.rerere.rikkahub.ui.components.ai.maxEnabledModels
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.components.ui.QRCodeScannerDialog
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.components.ui.decodeProviderSetting
import me.rerere.rikkahub.ui.components.ui.longPressReorder
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import me.rerere.rikkahub.ui.hooks.rememberSharedPreferenceString
import me.rerere.rikkahub.ui.pages.setting.components.ProviderConnectionTestSheet
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.OutlinedButton
import me.rerere.rikkahub.ui.style.TextButton
import kotlinx.coroutines.delay
import kotlin.time.Instant
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.adaptiveCornerRadius
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPadding
import me.rerere.rikkahub.ui.theme.adaptiveStyledShape
import me.rerere.rikkahub.utils.ImageUtils
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.uuid.Uuid

private const val LOCK_STATUS_REFRESH_MILLIS = 15_000L

// 提供商页的列表条目：分组标题和提供商各自是一个可拖拽条目。
// 拖标题就是排分组，拖提供商就是排组内顺序，两者共用同一份 LazyColumn 下标。
private sealed interface ProviderListEntry {
    val key: String

    data class GroupHeader(
        val name: String?,
        val count: Int,
    ) : ProviderListEntry {
        override val key: String get() = providerGroupKey(name)
    }

    data class ProviderRow(
        val provider: ProviderSetting,
        val group: String?,
    ) : ProviderListEntry {
        override val key: String get() = "provider:${provider.id}"
    }
}

@Composable
fun SettingProviderPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var searchQuery by remember { mutableStateOf("") }
    // null 表示全部；进详情页再返回时保留筛选
    var selectedCategory by rememberSaveable { mutableStateOf<ProviderCategory?>(null) }
    var deleteTarget by remember { mutableStateOf<ProviderSetting?>(null) }
    val detailedStylePref = rememberSharedPreferenceBoolean(PROVIDER_OPENAGW_STYLE_KEY, defaultValue = false)
    val detailedStyle = detailedStylePref.value
    var testTarget by remember { mutableStateOf<ProviderSetting?>(null) }
    var testSheetVisible by remember { mutableStateOf(false) }
    val lazyListState = rememberLazyListState()

    // 整页共用一只时钟，跨过锁定开始/结束时刻时自动刷新标签，不为每张卡片各起一个协程
    var lockNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(LOCK_STATUS_REFRESH_MILLIS)
            lockNowMillis = System.currentTimeMillis()
        }
    }

    val removedBuiltIns = remember(settings.deletedBuiltInProviderIds) {
        DEFAULT_PROVIDERS.filter { it.id.toString() in settings.deletedBuiltInProviderIds }
    }

    val maximum = remember(settings.providers) { settings.providers.maxEnabledModels() }
    val availableCategories = remember(settings.providers) {
        val present = settings.providers.map { it.category }.toSet()
        ProviderCategory.entries.filter { it in present }
    }
    // 该类别的最后一个提供商被删掉后回到全部
    val activeCategory = selectedCategory?.takeIf { it in availableCategories }
    val filteredProviders = remember(settings.providers, searchQuery, activeCategory) {
        settings.providers.filter { provider ->
            (activeCategory == null || provider.category == activeCategory) &&
                (searchQuery.isBlank() || provider.name.contains(searchQuery, ignoreCase = true))
        }
    }
    // 拖动按完整列表的下标写回，列表被过滤时下标对不上
    val canReorder = searchQuery.isBlank() && activeCategory == null

    val groupOf: (ProviderSetting) -> String? = { provider ->
        settings.providerGroupAssignments[provider.id.toString()]
    }
    // 一个分组都没有时保持原来的平铺列表，不给只用默认分组的用户硬塞一个「未分组」标题
    val grouped = settings.providerGroups.isNotEmpty()
    val orderedGroups = remember(settings.providerGroups, settings.providers, settings.providerGroupAssignments) {
        settings.orderedProviderGroups()
    }
    // 折叠状态落在 SharedPreferences 里：进详情页再返回、切主题重建、杀进程之后分组仍收着。
    // 这是纯界面状态，不进 Settings
    val collapsedGroupsPref = rememberSharedPreferenceString(COLLAPSED_GROUPS_KEY)
    val collapsedGroups = remember(
        collapsedGroupsPref.value,
        settings.providerGroups,
        settings.providers,
        settings.providerGroupAssignments,
    ) {
        settings.pruneCollapsedGroups(decodeCollapsedGroups(collapsedGroupsPref.value))
    }
    fun setGroupCollapsed(key: String, collapsed: Boolean) {
        val updated = if (collapsed) collapsedGroups + key else collapsedGroups - key
        collapsedGroupsPref.value = encodeCollapsedGroups(settings.pruneCollapsedGroups(updated))
    }

    // 有提供商的分组才占位置；一个命名分组都没有时退回平铺，不单独给「未分组」加标题
    val groupSections = orderedGroups.map { name ->
        name to filteredProviders.filter { groupOf(it) == name }
    }.filter { (_, providers) -> providers.isNotEmpty() }
    val ungroupedProviders = filteredProviders.filter { groupOf(it) == null }
    val showGroupHeaders = grouped && groupSections.isNotEmpty()

    val entries: List<ProviderListEntry> = if (searchQuery.isNotBlank() || !showGroupHeaders) {
        // 搜索结果拍平：过滤后的下标和真实设置里的顺序对不上，拖拽同时禁用
        filteredProviders.map { ProviderListEntry.ProviderRow(it, groupOf(it)) }
    } else {
        buildList {
            groupSections.forEach { (groupName, groupProviders) ->
                add(ProviderListEntry.GroupHeader(groupName, groupProviders.size))
                if (providerGroupKey(groupName) !in collapsedGroups) {
                    groupProviders.forEach { add(ProviderListEntry.ProviderRow(it, groupName)) }
                }
            }
            if (ungroupedProviders.isNotEmpty()) {
                add(ProviderListEntry.GroupHeader(null, ungroupedProviders.size))
                if (UNGROUPED_GROUP_KEY !in collapsedGroups) {
                    ungroupedProviders.forEach { add(ProviderListEntry.ProviderRow(it, null)) }
                }
            }
        }
    }
    // 拖拽回调是建表时记住的，用最新的条目表算目的地，别拿第一次组合的那份
    val currentEntries by rememberUpdatedState(entries)

    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        if (!canReorder) return@rememberReorderableLazyListState
        val entriesNow = currentEntries
        val fromEntry = entriesNow.getOrNull(from.index) ?: return@rememberReorderableLazyListState
        val toEntry = entriesNow.getOrNull(to.index) ?: return@rememberReorderableLazyListState
        when {
            // 分组头：落在另一个分组头或它的提供商上都算换到这个分组的位置
            fromEntry is ProviderListEntry.GroupHeader -> {
                // 未分组那一栏固定在最末尾，不参与排序
                val fromName = fromEntry.name ?: return@rememberReorderableLazyListState
                val targetName = when (toEntry) {
                    is ProviderListEntry.GroupHeader -> toEntry.name
                    is ProviderListEntry.ProviderRow -> toEntry.group
                }
                if (targetName == null || targetName == fromName) {
                    return@rememberReorderableLazyListState
                }
                // 空分组不显示，但留在原来的槽位：只重排看得见的名字
                vm.updateSettings { latest -> latest.reorderProviderGroup(fromName, targetName) }
            }

            // 提供商：只在同一组里换位置。跨组会改动分组归属，不在这个手势里做
            fromEntry is ProviderListEntry.ProviderRow &&
                toEntry is ProviderListEntry.ProviderRow &&
                fromEntry.group == toEntry.group -> {
                val group = fromEntry.group
                val movedProvider = fromEntry.provider
                val targetProvider = toEntry.provider
                vm.updateSettings { latest ->
                    latest.reorderProviderWithinGroup(
                        movedId = movedProvider.id,
                        targetId = targetProvider.id,
                        group = group,
                    )
                }
            }
        }
    }

    // 设置是异步写入的，等新提供商真正出现在列表里再滚过去；新建时会跳详情页，所以要能跨页面保存
    var pendingScrollId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingScrollId, entries) {
        val id = pendingScrollId ?: return@LaunchedEffect
        val index = entries.indexOfFirst { entry ->
            entry is ProviderListEntry.ProviderRow && entry.provider.id.toString() == id
        }
        if (index >= 0) {
            lazyListState.animateScrollToItem(index)
            pendingScrollId = null
        }
    }

    fun addProvider(provider: ProviderSetting) {
        // 搜索词和类别都可能把新提供商过滤掉
        searchQuery = ""
        // 新提供商没有分组，落在未分组里；它被折叠时滚不过去
        if (UNGROUPED_GROUP_KEY in collapsedGroups) setGroupCollapsed(UNGROUPED_GROUP_KEY, false)
        selectedCategory = null
        pendingScrollId = provider.id.toString()
        vm.updateSettings { latest ->
            // 连点时第二次写入已经能看到第一次的结果，避免出现重复 id
            if (latest.providers.any { it.id == provider.id }) return@updateSettings latest
            latest.copy(providers = listOf(provider) + latest.providers)
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(text = stringResource(R.string.setting_provider_page_title))
                },
                navigationIcon = {
                    BackButton()
                },
                actions = {
                    ImportProviderButton {
                        addProvider(it.copyProvider(Uuid.random()))
                    }
                    AddButton(
                        removedBuiltIns = removedBuiltIns,
                        onRestore = { provider ->
                            searchQuery = ""
                            if (UNGROUPED_GROUP_KEY in collapsedGroups) {
                                setGroupCollapsed(UNGROUPED_GROUP_KEY, false)
                            }
                            pendingScrollId = provider.id.toString()
                            vm.updateSettings { latest -> latest.restoreProvider(provider) }
                        },
                    ) { provider ->
                        addProvider(provider)
                        navController.navigate(Screen.SettingProviderDetail(providerId = provider.id.toString()))
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.pageContainerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            // Search bar
            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .adaptiveHorizontalPadding(16.dp)
                    .padding(vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.setting_provider_page_search_providers)) },
                leadingIcon = {
                    Icon(HugeIcons.Search01, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.clear))
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )

            ProviderStyleSwitchRow(
                detailed = detailedStyle,
                onDetailedChange = { detailedStylePref.value = it },
            )
            ProviderCategoryFilter(
                categories = availableCategories,
                selected = activeCategory,
                onSelect = { selectedCategory = it },
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .imePadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp) +
                    PaddingValues(bottom = innerPadding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                state = lazyListState,
            ) {
                items(entries, key = { it.key }) { entry ->
                    when (entry) {
                        is ProviderListEntry.GroupHeader -> {
                            ReorderableItem(
                                state = reorderableState,
                                key = entry.key,
                            ) { isDragging ->
                                ProviderGroupHeader(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (showGroupHeaders && entry.name != null && groupSections.size > 1) {
                                                longPressReorder(isDragging)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    name = entry.name,
                                    count = entry.count,
                                    collapsed = entry.key in collapsedGroups,
                                    onClick = {
                                        setGroupCollapsed(entry.key, entry.key !in collapsedGroups)
                                    },
                                )
                            }
                        }

                        is ProviderListEntry.ProviderRow -> {
                            val proxyHost = entry.provider.proxyHost()?.let { settings.proxyKey(it) ?: it }
                            ReorderableItem(
                                state = reorderableState,
                                key = entry.key,
                            ) { isDragging ->
                                ProviderItem(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(longPressReorder(isDragging, enabled = canReorder)),
                                    provider = entry.provider,
                                    group = groupOf(entry.provider),
                                    proxyUrl = proxyHost?.let { settings.providerProxies[it] },
                                    maximum = maximum,
                                    detailedStyle = detailedStyle,
                                    nowMillis = lockNowMillis,
                                    onClick = {
                                        navController.navigate(
                                            Screen.SettingProviderDetail(
                                                providerId = entry.provider.id.toString()
                                            )
                                        )
                                    },
                                    onToggleEnabled = { enabled ->
                                        vm.updateSettings { latest ->
                                            latest.copy(
                                                providers = latest.providers.map { current ->
                                                    if (current.id == entry.provider.id) {
                                                        current.copyProvider(enabled = enabled)
                                                    } else {
                                                        current
                                                    }
                                                }
                                            )
                                        }
                                    },
                                    onTest = {
                                        testTarget = entry.provider
                                        testSheetVisible = true
                                    },
                                    onDelete = {
                                        deleteTarget = entry.provider
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    testTarget?.let { target ->
        ProviderConnectionTestSheet(
            visible = testSheetVisible,
            internalProvider = target,
            onDismissRequest = { testSheetVisible = false },
        )
    }

    RikkaConfirmDialog(
        show = deleteTarget != null,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            deleteTarget?.let { target ->
                vm.updateSettings { latest -> latest.removeProvider(target.id) }
            }
            deleteTarget = null
        },
        onDismiss = { deleteTarget = null },
    ) {
        Text(stringResource(R.string.setting_provider_page_delete_dialog_text))
    }
}

@Composable
private fun ProviderCategoryFilter(
    categories: List<ProviderCategory>,
    selected: ProviderCategory?,
    onSelect: (ProviderCategory?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf(null) + categories).forEach { category ->
            FilterChip(
                selected = category == selected,
                onClick = { onSelect(category) },
                label = { Text(category.label()) },
                shape = CircleShape,
            )
        }
    }
}

@Composable
private fun ProviderCategory?.label(): String = stringResource(
    when (this) {
        null -> R.string.setting_provider_page_category_all
        ProviderCategory.OFFICIAL -> R.string.setting_provider_page_category_official
        ProviderCategory.AGGREGATOR -> R.string.setting_provider_page_category_aggregator
        ProviderCategory.THIRD_PARTY -> R.string.setting_provider_page_category_third_party
        ProviderCategory.CUSTOM -> R.string.setting_provider_page_category_custom
    }
)

@Composable
private fun ImportProviderButton(
    onAdd: (ProviderSetting) -> Unit
) {
    val toaster = LocalToaster.current
    val context = LocalContext.current
    var showImportDialog by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }

    if (showScanner) {
        QRCodeScannerDialog(
            onResult = { content ->
                showScanner = false
                handleScannedQRCode(content, onAdd, toaster, context)
            },
            onPermissionDenied = {
                showScanner = false
                toaster.show(context.getString(R.string.setting_provider_page_no_permission), type = ToastType.Error)
            },
            onDismissRequest = { showScanner = false },
        )
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let {
            handleImageQRCode(it, onAdd, toaster, context)
        }
    }

    IconButton(
        onClick = {
            showImportDialog = true
        }
    ) {
        Icon(HugeIcons.FileImport, null)
    }

    if (showImportDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.setting_provider_page_import_dialog_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                val dismissThen = rememberDialogDismiss()
                Column(
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.setting_provider_page_import_dialog_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // 主要操作：扫描二维码
                        Button(
                            onClick = {
                                dismissThen {
                                    showImportDialog = false
                                    showScanner = true
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Camera01,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.setting_provider_page_scan_qr_code),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        // 次要操作：从相册选择
                        OutlinedButton(
                            onClick = {
                                dismissThen {
                                    showImportDialog = false
                                    pickImageLauncher.launch(
                                        androidx.activity.result.PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Image02,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.setting_provider_page_select_from_gallery),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = { dismissThen { showImportDialog = false } },
                    shape = MaterialTheme.shapes.large
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        )
    }
}

private fun handleScannedQRCode(
    content: String,
    onAdd: (ProviderSetting) -> Unit,
    toaster: me.rerere.ui.toast.ToasterState,
    context: android.content.Context
) {
    runCatching {
        val setting = decodeProviderSetting(content)
        onAdd(setting)
        toaster.show(
            context.getString(R.string.setting_provider_page_import_success),
            type = ToastType.Success
        )
    }.onFailure { error ->
        toaster.show(
            context.getString(R.string.setting_provider_page_qr_decode_failed, error.message ?: ""),
            type = ToastType.Error
        )
    }
}

private fun handleImageQRCode(
    uri: Uri,
    onAdd: (ProviderSetting) -> Unit,
    toaster: me.rerere.ui.toast.ToasterState,
    context: android.content.Context
) {
    runCatching {
        // 使用ImageUtils解析二维码
        val qrContent = ImageUtils.decodeQRCodeFromUri(context, uri)

        if (qrContent.isNullOrEmpty()) {
            toaster.show(
                context.getString(R.string.setting_provider_page_no_qr_found),
                type = ToastType.Error
            )
            return
        }

        val setting = decodeProviderSetting(qrContent)
        onAdd(setting)
        toaster.show(
            context.getString(R.string.setting_provider_page_import_success),
            type = ToastType.Success
        )
    }.onFailure { error ->
        toaster.show(
            context.getString(R.string.setting_provider_page_image_qr_decode_failed, error.message ?: ""),
            type = ToastType.Error
        )
    }
}


// 新建时只选类型，其余配置到详情页里填
@Composable
private fun AddButton(
    removedBuiltIns: List<ProviderSetting>,
    onRestore: (ProviderSetting) -> Unit,
    onAdd: (ProviderSetting) -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    val templates = remember {
        buildList<ProviderSetting> {
            add(ProviderSetting.OpenAI())
            add(ProviderSetting.Google())
            add(ProviderSetting.Claude())
            add(ProviderSetting.ChatGPT())
            add(ProviderSetting.Grok())
            add(ProviderSetting.DeepSeekAccount())
        }
    }

    IconButton(
        onClick = { showSheet = true }
    ) {
        Icon(HugeIcons.Add01, stringResource(R.string.add))
    }

    SaltModalSheet(
        visible = showSheet,
        onDismissRequest = { showSheet = false },
        title = stringResource(R.string.setting_provider_page_add_provider),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                templates.fastForEachIndexed { index, template ->
                    Surface(
                        onClick = {
                            showSheet = false
                            onAdd(template.copyProvider(Uuid.random()))
                        },
                        shape = adaptiveStyledShape(
                            topRadius = if (index == 0) adaptiveCornerRadius(20.dp) else adaptiveCornerRadius(4.dp),
                            bottomRadius = if (index == templates.size - 1) adaptiveCornerRadius(20.dp) else adaptiveCornerRadius(4.dp),
                        ),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val typeName = template.typeName()
                            AutoAIIcon(
                                name = typeName,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = typeName,
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(HugeIcons.ArrowRight01, contentDescription = null)
                        }
                    }
                }
            }

            if (removedBuiltIns.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.setting_provider_page_restore_builtin),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    removedBuiltIns.fastForEachIndexed { index, provider ->
                        Surface(
                            onClick = {
                                showSheet = false
                                onRestore(provider)
                            },
                            shape = adaptiveStyledShape(
                                topRadius = if (index == 0) adaptiveCornerRadius(20.dp) else adaptiveCornerRadius(4.dp),
                                bottomRadius = if (index == removedBuiltIns.size - 1) adaptiveCornerRadius(20.dp) else adaptiveCornerRadius(4.dp),
                            ),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AutoAIIcon(
                                    name = provider.name,
                                    modifier = Modifier.size(40.dp),
                                )
                                Text(
                                    text = provider.name,
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(HugeIcons.Add01, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
    }
}

// 类型的显示名，和用户可改的 ProviderSetting.name 分开
@Composable
private fun ProviderSetting.typeName(): String = when (this) {
    is ProviderSetting.OpenAI -> "OpenAI"
    is ProviderSetting.Google -> "Google"
    is ProviderSetting.Claude -> "Claude"
    is ProviderSetting.ChatGPT -> stringResource(R.string.setting_provider_page_type_subscription, "ChatGPT")
    is ProviderSetting.Grok -> stringResource(R.string.setting_provider_page_type_subscription, "Grok")
    is ProviderSetting.DeepSeekAccount -> stringResource(R.string.setting_provider_page_type_account, "DeepSeek")
}

@Composable
private fun ProviderItem(
    group: String?,
    proxyUrl: String?,
    maximum: Int,
    provider: ProviderSetting,
    detailedStyle: Boolean,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val lockedUntil = remember(provider.guard, nowMillis) {
        provider.guard.lockState(Instant.fromEpochMilliseconds(nowMillis)).lockedUntil
    }
    AnimatedProviderCard(
        detailed = detailedStyle,
        transitionKey = "provider.card.style.${provider.id}",
        modifier = modifier,
        compact = {
            ProviderPianoCard(
                provider = provider,
                group = group,
                maximum = maximum,
                modifier = Modifier.fillMaxWidth(),
                onClick = onClick,
                subtitle = {
                    if (lockedUntil != null || provider.name == "AiHubMix") FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (lockedUntil != null) {
                            Tag(type = TagType.ERROR) {
                                Text(
                                    stringResource(
                                        R.string.setting_provider_page_locked,
                                        formatGuardTime(context, lockedUntil),
                                    )
                                )
                            }
                        }
                        if (provider.name == "AiHubMix") {
                            Tag(type = TagType.INFO) {
                                Text(stringResource(R.string.setting_provider_page_aihubmix_discount))
                            }
                        }
                    }
                },
            ) {
                ItemActionMenu(
                    actions = listOf(
                        ItemAction(
                            text = stringResource(R.string.delete),
                            icon = HugeIcons.Delete01,
                            destructive = true,
                            onClick = onDelete,
                        ),
                    )
                )
            }
        },
        detailedContent = {
            ProviderOpenAgwCard(
                provider = provider,
                group = group,
                proxyUrl = proxyUrl,
                maximum = maximum,
                lockedUntil = lockedUntil,
                onClick = onClick,
                onToggleEnabled = onToggleEnabled,
                onTest = onTest,
                onDelete = onDelete,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}

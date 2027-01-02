package me.rerere.rikkahub.ui.pages.setting
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.supportsQuota
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Connect
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FloppyDisk
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.hugeicons.stroke.Add01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.account.preserveCredential
import me.rerere.rikkahub.data.datastore.removeProvider
import me.rerere.rikkahub.data.datastore.withProviderAvatar
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.remote.proxyHost
import me.rerere.rikkahub.data.remote.proxyKey
import me.rerere.rikkahub.ui.components.ai.ProviderQuotaText
import me.rerere.rikkahub.ui.components.dock.PageDockClearance
import me.rerere.rikkahub.ui.components.dock.DockAction
import me.rerere.rikkahub.ui.components.dock.ProvidePageDock
import me.rerere.rikkahub.ui.components.dock.SpectrumColors
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.ProviderAvatar
import me.rerere.rikkahub.ui.components.ui.ProviderAvatarButton
import me.rerere.rikkahub.ui.components.ui.ShareSheet
import me.rerere.rikkahub.ui.components.ui.SiliconFlowPowerByIcon
import me.rerere.rikkahub.ui.components.ui.rememberShareSheetState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.assistant.detail.CustomHeaders
import me.rerere.rikkahub.ui.pages.setting.components.ProviderConfigure
import me.rerere.rikkahub.ui.pages.setting.components.ProviderConnectionTestSheet
import me.rerere.rikkahub.ui.pages.setting.components.ProviderGuardSettings
import me.rerere.rikkahub.ui.pages.setting.components.SettingProviderQuotaQuery
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.RadioButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.style.TopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold

private enum class ProviderDetailTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    CONFIG(HugeIcons.Tools, R.string.setting_provider_page_configuration),
    MODELS(HugeIcons.Package01, R.string.setting_provider_page_models),
    ADVANCED(HugeIcons.Settings03, R.string.setting_provider_page_advanced_settings);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun SettingProviderDetailPage(id: Uuid, vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val provider = settings.providers.find { it.id == id }
    if (provider == null) {
        // 提供商在别处被删掉了：留一个能按返回的壳，别把用户丢在一张空白页上
        LaunchedEffect(Unit) {
            delay(400)
            navController.popBackStack()
        }
        Box(modifier = Modifier.fillMaxSize()) {
            BackButton(modifier = Modifier.padding(16.dp))
        }
        return
    }
    val pager = rememberPagerState { ProviderDetailTab.entries.size }
    val toaster = LocalToaster.current
    val context = LocalContext.current

    val savedAvatar = settings.providerAvatars[id.toString()] ?: Avatar.Dummy
    var avatarDraft by remember(id, savedAvatar) { mutableStateOf(savedAvatar) }
    // 草稿归详情页持有；翻到模型页不丢图，换图或放弃编辑时才回收未保存的副本。
    val pendingUrl = avatarDraft.mediaUrl?.takeUnless { it == savedAvatar.mediaUrl }
    DisposableEffect(id, pendingUrl) {
        onDispose { pendingUrl?.let { vm.discardUnusedProviderAvatar(it) } }
    }

    // 模型和高级设置各自直接保存，不能顺带提交配置页的头像草稿。
    fun onEdit(newProvider: ProviderSetting, avatar: Avatar? = null) {
        vm.updateProvider(id) { latest ->
            val edited = latest.copy(
                providers = latest.providers.map {
                    if (newProvider.id == it.id) {
                        newProvider.preserveCredential(it)
                    } else {
                        it
                    }
                }
            )
            if (avatar == null) edited else edited.withProviderAvatar(newProvider.id, avatar)
        }
    }
    val onDelete = {
        vm.updateProvider(id) { latest -> latest.removeProvider(id) }
        navController.popBackStack()
    }
    val modelFabActions = remember(provider.id) { ProviderModelFabActions() }

    var internalProvider by remember(provider) { mutableStateOf(provider) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showTestSheet by remember { mutableStateOf(false) }
    val saveConfig = { draft: ProviderSetting ->
        onEdit(draft.copyProvider(name = draft.name.trim()), avatarDraft)
        toaster.show(
            context.getString(R.string.setting_provider_page_save_success),
            type = ToastType.Success,
        )
    }

    // 详情页持有 Dock，避免 Pager 卸载配置页时一并收回模型操作。
    val currentTab = pager.currentPage
    val configTab = currentTab == ProviderDetailTab.CONFIG.ordinal
    val modelsTab = currentTab == ProviderDetailTab.MODELS.ordinal
    LaunchedEffect(modelsTab) {
        if (!modelsTab) modelFabActions.resetSelection()
    }
    ProvidePageDock(
        primary = DockAction(
            icon = if (modelsTab) HugeIcons.Package01 else HugeIcons.FloppyDisk,
            label = stringResource(
                if (modelsTab) R.string.setting_provider_page_avaliable_models
                else R.string.setting_provider_page_save
            ),
            onClick = if (modelsTab) modelFabActions::openCatalog else { { saveConfig(internalProvider) } },
        ),
        sides = when {
            configTab -> listOf(
                DockAction(
                    icon = HugeIcons.Connect,
                    label = stringResource(R.string.setting_provider_page_test_connection),
                    color = SpectrumColors.first(),
                ) { showTestSheet = true },
                DockAction(
                    icon = HugeIcons.Delete01,
                    label = stringResource(R.string.delete),
                    color = SpectrumColors.last(),
                ) { showDeleteDialog = true },
            )
            modelsTab -> listOf(
                DockAction(
                    icon = HugeIcons.Add01,
                    label = stringResource(R.string.setting_provider_page_add_new_model),
                    color = SpectrumColors.first(),
                    onClick = modelFabActions::addModel,
                ),
                DockAction(
                    icon = HugeIcons.Tick01,
                    label = stringResource(
                        when {
                            modelFabActions.selectionMode && modelFabActions.selectedCount > 0 ->
                                R.string.setting_provider_page_move_selected_models
                            modelFabActions.selectionMode -> R.string.cancel
                            else -> R.string.setting_provider_page_select_models
                        }
                    ),
                    color = SpectrumColors.last(),
                    onClick = modelFabActions::selectOrMove,
                ),
            )
            else -> emptyList()
        },
        visible = (configTab || modelsTab) && !WindowInsets.isImeVisible,
    )

    Scaffold(
        containerColor = CustomColors.pageContainerColor,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    BackButton()
                },
                colors = CustomColors.topBarColors,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ProviderAvatar(
                            provider = internalProvider,
                            modifier = Modifier.size(28.dp),
                            value = avatarDraft,
                        )
                        Text(text = provider.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    // 账号型提供商离开账号就没法用
                    if (provider !is ProviderSetting.Account) {
                        val shareSheetState = rememberShareSheetState()
                        ShareSheet(shareSheetState)
                        IconButton(
                            onClick = {
                                shareSheetState.show(provider)
                            }
                        ) {
                            Icon(HugeIcons.Share01, null)
                        }
                    }
                }
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(it.viewport)
                .consumeWindowInsets(it.viewport)
        ) {
            PagerTabs(
                pagerState = pager,
                tabs = ProviderDetailTab.entries,
                modifier = Modifier.padding(vertical = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (ProviderDetailTab.entries[page]) {
                    ProviderDetailTab.CONFIG -> {
                        SettingProviderConfigPage(
                            provider = provider,
                            vm = vm,
                            internalProvider = internalProvider,
                            onDraftChange = { internalProvider = it },
                            baseUrlLeadingIcon = {
                                ProviderAvatarButton(internalProvider, avatarDraft) { avatarDraft = it }
                            },
                            onCommit = {
                                internalProvider = it
                                saveConfig(it)
                            },
                        )
                    }

                    ProviderDetailTab.MODELS -> {
                        SettingProviderModelPage(
                            provider = provider,
                            onEdit = { onEdit(it) },
                            fabActions = modelFabActions,
                        )
                    }

                    ProviderDetailTab.ADVANCED -> {
                        SettingProviderAdvancedPage(
                            provider = provider,
                            onEdit = { onEdit(it) }
                        )
                    }
                }
            }
        }
    }

    ProviderConnectionTestSheet(
        visible = showTestSheet,
        internalProvider = internalProvider,
        onDismissRequest = { showTestSheet = false },
    )

    // Delete confirmation dialog
    if (showDeleteDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = {
                Text(stringResource(R.string.confirm_delete))
            },
            text = {
                Text(stringResource(R.string.setting_provider_page_delete_dialog_text))
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { showDeleteDialog = false } }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = {
                        dismissThen {
                            showDeleteDialog = false
                            onDelete()
                        }
                    }
                ) {
                    Text(stringResource(R.string.delete))
                }
            }
        )
    }
}

@Composable
private fun SettingProviderConfigPage(
    provider: ProviderSetting,
    vm: SettingVM,
    internalProvider: ProviderSetting,
    onDraftChange: (ProviderSetting) -> Unit,
    baseUrlLeadingIcon: @Composable () -> Unit,
    onCommit: (ProviderSetting) -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val providerId = provider.id.toString()
    val group = settings.providerGroupAssignments[providerId]
    val proxyHost = internalProvider.proxyHost()?.let { settings.proxyKey(it) ?: it }
    val proxyUrl = proxyHost?.let { settings.providerProxies[it] }
    var showGroupDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var proxyInput by remember { mutableStateOf("") }
    var proxyUsername by remember { mutableStateOf("") }
    var proxyPassword by remember { mutableStateOf("") }

    fun deleteGroup(name: String) {
        vm.updateSettings { latest ->
            latest.copy(
                providerGroups = latest.providerGroups - name,
                providerGroupAssignments = latest.providerGroupAssignments.filterValues { it != name },
            )
        }
    }

    fun assignGroup(name: String?) {
        vm.updateSettings { latest ->
            latest.copy(
                providerGroups = if (name != null && name !in latest.providerGroups) {
                    latest.providerGroups + name
                } else {
                    latest.providerGroups
                },
                providerGroupAssignments = if (name == null) {
                    latest.providerGroupAssignments - providerId
                } else {
                    latest.providerGroupAssignments + (providerId to name)
                },
            )
        }
    }

    if (showGroupDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showGroupDialog = false },
            title = { Text(stringResource(R.string.setting_provider_group_title)) },
            text = {
                val dismissThen = rememberDialogDismiss()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                dismissThen {
                                    assignGroup(null)
                                    showGroupDialog = false
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = group == null, onClick = null)
                        Text(stringResource(R.string.setting_provider_group_none))
                    }
                    settings.providerGroups.forEach { name ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    dismissThen {
                                        assignGroup(name)
                                        showGroupDialog = false
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = group == name, onClick = null)
                            Text(
                                text = name,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { deleteGroup(name) }) {
                                Icon(
                                    imageVector = HugeIcons.Delete01,
                                    contentDescription = stringResource(R.string.setting_provider_group_delete),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        label = { Text(stringResource(R.string.setting_provider_group_new)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    enabled = newGroupName.isNotBlank(),
                    onClick = {
                        dismissThen {
                            assignGroup(newGroupName.trim())
                            newGroupName = ""
                            showGroupDialog = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.setting_provider_group_create))
                }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { showGroupDialog = false } }) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            },
        )
    }

    if (showProxyDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showProxyDialog = false },
            title = { Text(stringResource(R.string.setting_provider_proxy_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.setting_provider_proxy_desc))
                    OutlinedTextField(
                        value = proxyInput,
                        onValueChange = { proxyInput = it },
                        placeholder = { Text("http://127.0.0.1:7890 / socks5://127.0.0.1:1080") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = proxyUsername,
                        onValueChange = { proxyUsername = it },
                        label = { Text(stringResource(R.string.setting_provider_proxy_username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = proxyPassword,
                        onValueChange = { proxyPassword = it },
                        label = { Text(stringResource(R.string.setting_provider_proxy_password)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (proxyUrl != null) {
                        val dismissThen = rememberDialogDismiss()
                        TextButton(
                            onClick = {
                                dismissThen {
                                    vm.updateSettings { latest ->
                                        if (proxyHost == null) {
                                            latest
                                        } else {
                                            latest.copy(
                                                providerProxies = latest.providerProxies - proxyHost,
                                                providerProxyUsernames = latest.providerProxyUsernames - proxyHost,
                                                providerProxyPasswords = latest.providerProxyPasswords - proxyHost,
                                            )
                                        }
                                    }
                                    showProxyDialog = false
                                }
                            },
                        ) {
                            Text(stringResource(R.string.setting_provider_proxy_clear))
                        }
                    }
                }
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = {
                        dismissThen {
                            val host = proxyHost
                            if (host != null) {
                                vm.updateSettings { latest ->
                                    latest.copy(
                                        providerProxies = if (proxyInput.isBlank()) {
                                            latest.providerProxies - host
                                        } else {
                                            latest.providerProxies + (host to proxyInput.trim())
                                        },
                                        providerProxyUsernames = if (proxyInput.isBlank() || proxyUsername.isBlank()) {
                                            latest.providerProxyUsernames - host
                                        } else {
                                            latest.providerProxyUsernames + (host to proxyUsername.trim())
                                        },
                                        providerProxyPasswords = if (proxyInput.isBlank() || proxyPassword.isBlank()) {
                                            latest.providerProxyPasswords - host
                                        } else {
                                            latest.providerProxyPasswords + (host to proxyPassword)
                                        },
                                    )
                                }
                            }
                            showProxyDialog = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.assistant_page_save))
                }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { showProxyDialog = false } }) {
                    Text(stringResource(R.string.assistant_page_cancel))
                }
            },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .padding(bottom = if (WindowInsets.isImeVisible) 0.dp else PageDockClearance),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ProviderConfigure(
                provider = internalProvider,
                allowTypeSwitch = true,
                baseUrlLeadingIcon = baseUrlLeadingIcon,
                onEdit = onDraftChange,
                // 模型的导入、选择、删除会直接动文件，设置不能只停在草稿里
                onCommit = onCommit,
            )

            val openProxyDialog = {
                proxyInput = proxyUrl.orEmpty()
                proxyUsername = proxyHost?.let { settings.providerProxyUsernames[it] }.orEmpty()
                proxyPassword = proxyHost?.let { settings.providerProxyPasswords[it] }.orEmpty()
                showProxyDialog = true
            }
            CardGroup {
                item(
                    onClick = { showGroupDialog = true },
                    headlineContent = { Text(stringResource(R.string.setting_provider_group_title)) },
                    supportingContent = { Text(group ?: stringResource(R.string.setting_provider_group_none)) },
                )
                item(
                    onClick = openProxyDialog,
                    headlineContent = { Text(stringResource(R.string.setting_provider_proxy_title)) },
                    supportingContent = { Text(proxyUrl ?: stringResource(R.string.setting_provider_proxy_desc_short)) },
                )
            }

            // 账号类的额度查询写死在 Provider 里，没有这一项
            (internalProvider as? ProviderSetting.ApiKey)?.let { apiKeyProvider ->
                SettingProviderQuotaQuery(
                    provider = apiKeyProvider,
                    // 额度按已保存的配置查，没开就不留这一行
                    supportingContent = if (provider.supportsQuota) {
                        {
                            ProviderQuotaText(
                                providerSetting = provider,
                                maxLines = 2,
                                refreshIntervalMillis = provider.guard.quotaRefreshSeconds * 1_000L,
                            )
                        }
                    } else null,
                    onEdit = { onDraftChange(apiKeyProvider.withQuotaQuery(it)) }
                )
            }

            // 硅基流动图标
            if (provider is ProviderSetting.OpenAI && provider.baseUrl.contains("siliconflow.cn")) {
                SiliconFlowPowerByIcon(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingProviderModelPage(
    provider: ProviderSetting,
    onEdit: (ProviderSetting) -> Unit,
    fabActions: ProviderModelFabActions,
) {
    ModelList(
        providerSetting = provider,
        onUpdateProvider = onEdit,
        fabActions = fabActions,
    )
}

@Composable
private fun SettingProviderAdvancedPage(
    provider: ProviderSetting,
    onEdit: (ProviderSetting) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CustomHeaders(
            headers = provider.customHeaders,
            onUpdate = { headers ->
                onEdit(provider.copyProvider(customHeaders = headers))
            }
        )

        ProviderGuardSettings(
            provider = provider,
            onEdit = onEdit,
        )
    }
}

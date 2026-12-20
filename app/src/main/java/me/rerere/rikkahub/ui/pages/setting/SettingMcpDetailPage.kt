package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingToolbarDefaults.ScreenOffset
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.core.InputSchema
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FloppyDisk
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Tools
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.runtimeSetting
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.ai.mcp.McpToolType
import me.rerere.rikkahub.ui.components.fab.FabStripHeight
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.components.ui.ToolRuntimeSheet
import me.rerere.rikkahub.ui.components.ui.glassColor
import me.rerere.rikkahub.ui.components.ui.glassSegmentedButtonColors
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapseWhen
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapseHorizontal
import me.rerere.rikkahub.ui.style.Card
import me.rerere.rikkahub.ui.style.HorizontalDivider
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.TopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.LocalSettingsCards
import me.rerere.rikkahub.ui.theme.motionContentSize
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.ui.theme.rememberScaleFadeEnter
import me.rerere.rikkahub.ui.theme.rememberScaleFadeExit
import me.rerere.ui.components.FormItem
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.components.Switch
import me.rerere.ui.components.SwitchSize
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

private enum class McpDetailTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    BASIC(HugeIcons.Settings03, R.string.setting_mcp_page_basic_settings),
    TOOLS(HugeIcons.Tools, R.string.setting_mcp_page_tools);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun SettingMcpDetailPage(id: Uuid, vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val config = settings.mcpServers.find { it.id == id } ?: return
    val pager = rememberPagerState { McpDetailTab.entries.size }
    val toaster = LocalToaster.current
    val context = LocalContext.current
    // 草稿放在页面这一层，切到工具页再切回来不会丢掉没保存的修改
    var draft by remember { mutableStateOf(config) }

    val onSave = {
        // 只合并基础设置里能改的字段，工具列表和 OAuth 状态以后台同步写回的为准
        vm.updateSettings { latest ->
            latest.copy(
                mcpServers = latest.mcpServers.map { server ->
                    if (server.id == id) {
                        draft.clone(
                            commonOptions = server.commonOptions.copy(
                                enable = draft.commonOptions.enable,
                                name = draft.commonOptions.name,
                                headers = draft.commonOptions.headers,
                            )
                        )
                    } else {
                        server
                    }
                }
            )
        }
        toaster.show(
            context.getString(R.string.setting_provider_page_save_success),
            type = ToastType.Success
        )
    }
    val onDelete = {
        vm.updateSettings { latest ->
            latest.copy(mcpServers = latest.mcpServers.filter { it.id != id })
        }
        navController.popBackStack()
    }
    val onToolChange = { tool: McpTool ->
        vm.updateSettings { latest ->
            latest.copy(
                mcpServers = latest.mcpServers.map { server ->
                    if (server.id == id) {
                        server.clone(
                            commonOptions = server.commonOptions.copy(
                                tools = server.commonOptions.tools.map {
                                    if (it.name == tool.name) {
                                        it.copy(
                                            enable = tool.enable,
                                            needsApproval = tool.needsApproval,
                                            type = tool.type,
                                        )
                                    } else {
                                        it
                                    }
                                }
                            )
                        )
                    } else {
                        server
                    }
                }
            )
        }
    }

    Scaffold(
        containerColor = CustomColors.topBarColors.containerColor,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    BackButton()
                },
                colors = CustomColors.topBarColors,
                title = {
                    Text(
                        text = config.commonOptions.name.ifBlank { "MCP" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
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
                tabs = McpDetailTab.entries,
                modifier = Modifier.padding(vertical = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (McpDetailTab.entries[page]) {
                    McpDetailTab.BASIC -> {
                        McpBasicSettingsTab(
                            draft = draft,
                            onEdit = { draft = it },
                            onSave = onSave,
                            onDelete = onDelete,
                        )
                    }

                    McpDetailTab.TOOLS -> {
                        McpToolsConfigure(
                            config = config,
                            onToolChange = onToolChange,
                            toolRuntime = settings.toolRuntime,
                            onRuntimeChange = { name, setting ->
                                vm.updateSettings { latest ->
                                    latest.copy(
                                        toolRuntime = latest.toolRuntime + (name to setting.normalized())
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

@Composable
private fun McpBasicSettingsTab(
    draft: McpServerConfig,
    onEdit: (McpServerConfig) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    val canSave = draft.commonOptions.name.isNotBlank() && isValidMcpName(draft.commonOptions.name)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        McpCommonOptionsConfigure(
            config = draft,
            update = onEdit,
            modifier = Modifier.floatingToolbarVerticalNestedScroll(
                expanded = expanded,
                onExpand = { expanded = true },
                onCollapse = { expanded = false },
            ),
        )

        // 键盘弹出时收起，不然会盖住正在输入的那一行
        AnimatedVisibility(
            visible = !WindowInsets.isImeVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = -(ScreenOffset + FabStripHeight)),
            enter = rememberScaleFadeEnter(),
            exit = rememberScaleFadeExit(),
        ) {
            HorizontalFloatingToolbar(
                expanded = expanded,
                colors = CustomColors.floatingToolbarColors,
                leadingContent = {
                    IconButton(
                        onClick = {
                            showDeleteDialog = true
                        },
                    ) {
                        Icon(HugeIcons.Delete01, stringResource(R.string.delete))
                    }
                },
            ) {
                Button(
                    onClick = onSave,
                    enabled = canSave,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            HugeIcons.FloppyDisk,
                            contentDescription = stringResource(R.string.setting_mcp_page_save)
                        )
                        MotionExpandCollapseHorizontal(visible = expanded) {
                            Row {
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.setting_mcp_page_save))
                            }
                        }
                    }
                }
            }
        }
    }

    RikkaConfirmDialog(
        show = showDeleteDialog,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showDeleteDialog = false
            onDelete()
        },
        onDismiss = { showDeleteDialog = false },
    ) {
        Text(stringResource(R.string.common_delete_confirm_message, draft.commonOptions.name))
    }
}

@Composable
private fun McpFormItem(
    label: @Composable () -> Unit,
    description: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalSettingsCards.current) {
        CardGroup {
            formItem(headlineContent = label, supportingContent = description, content = content)
        }
    } else {
        FormItem(label = label, description = description, content = content)
    }
}

@Composable
private fun McpCommonOptionsConfigure(
    config: McpServerConfig,
    update: (McpServerConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // 底部留出悬浮工具栏的位置
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 128.dp + FabStripHeight),
        verticalArrangement = Arrangement.spacedBy(if (LocalSettingsCards.current) GridCardGap else 12.dp)
    ) {
        // 启用/禁用开关
        McpFormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_enable))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_enable_desc))
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.setting_mcp_page_enable))
                Spacer(Modifier.weight(1f))
                Switch(
                    trackColorUnchecked = glassColor(MaterialTheme.colorScheme.surfaceVariant),
                    checked = config.commonOptions.enable,
                    onCheckedChange = { enabled ->
                        update(
                            when (config) {
                                is McpServerConfig.SseTransportServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(enable = enabled)
                                )

                                is McpServerConfig.StreamableHTTPServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(enable = enabled)
                                )
                            }
                        )
                    }
                )
            }
        }

        if (!LocalSettingsCards.current) HorizontalDivider()

        // 名称输入框
        McpFormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_name))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_name_desc))
            }
        ) {
            val nameInvalid = !isValidMcpName(config.commonOptions.name)
            OutlinedTextField(
                value = config.commonOptions.name,
                onValueChange = { name ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )

                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )
                        }
                    )
                },
                label = { Text(stringResource(R.string.setting_mcp_page_name)) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.setting_mcp_page_name_placeholder)) },
                isError = nameInvalid,
                supportingText = if (nameInvalid) {
                    { Text(stringResource(R.string.setting_mcp_page_name_invalid)) }
                } else null
            )
        }

        if (!LocalSettingsCards.current) HorizontalDivider()

        // 传输类型选择
        McpFormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_transport_type))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_transport_type_desc))
            }
        ) {
            val transportTypes = listOf(
                "Streamable HTTP",
                "SSE"
            )
            val currentTypeIndex = when (config) {
                is McpServerConfig.StreamableHTTPServer -> 0
                is McpServerConfig.SseTransportServer -> 1
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                transportTypes.forEachIndexed { index, type ->
                    SegmentedButton(
                        colors = glassSegmentedButtonColors(),
                        shape = SegmentedButtonDefaults.itemShape(index, transportTypes.size),
                        onClick = {
                            if (index != currentTypeIndex) {
                                val newConfig = when (index) {
                                    0 -> McpServerConfig.StreamableHTTPServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                        url = when (config) {
                                            is McpServerConfig.SseTransportServer -> config.url
                                            is McpServerConfig.StreamableHTTPServer -> config.url
                                        }
                                    )

                                    1 -> McpServerConfig.SseTransportServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                        url = when (config) {
                                            is McpServerConfig.SseTransportServer -> config.url
                                            is McpServerConfig.StreamableHTTPServer -> config.url
                                        }
                                    )

                                    else -> config
                                }
                                update(newConfig)
                            }
                        },
                        selected = index == currentTypeIndex
                    ) {
                        Text(type)
                    }
                }
            }
        }

        if (!LocalSettingsCards.current) HorizontalDivider()

        // 服务器地址配置
        McpFormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_server_url))
            },
            description = {
                Text(
                    when (config) {
                        is McpServerConfig.SseTransportServer -> stringResource(R.string.setting_mcp_page_sse_url_desc)
                        is McpServerConfig.StreamableHTTPServer -> stringResource(R.string.setting_mcp_page_streamable_http_url_desc)
                    }
                )
            }
        ) {
            OutlinedTextField(
                value = when (config) {
                    is McpServerConfig.SseTransportServer -> config.url
                    is McpServerConfig.StreamableHTTPServer -> config.url
                },
                onValueChange = { url ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(url = url)
                            is McpServerConfig.StreamableHTTPServer -> config.copy(url = url)
                        }
                    )
                },
                label = { Text(stringResource(R.string.setting_mcp_page_url_label)) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> stringResource(R.string.setting_mcp_page_sse_url_placeholder)
                            is McpServerConfig.StreamableHTTPServer -> stringResource(R.string.setting_mcp_page_streamable_http_url_placeholder)
                        }
                    )
                }
            )
        }

        if (!LocalSettingsCards.current) HorizontalDivider()

        // 请求头配置
        McpFormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_custom_headers))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_custom_headers_desc))
            }
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                config.commonOptions.headers.forEachIndexed { index, header ->
                    var headerName by remember(header.first) { mutableStateOf(header.first) }
                    var headerValue by remember(header.second) { mutableStateOf(header.second) }
                    var headerValueVisible by rememberSaveable { mutableStateOf(false) }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = headerName,
                                onValueChange = {
                                    headerName = it
                                    val updatedHeaders =
                                        config.commonOptions.headers.toMutableList()
                                    updatedHeaders[index] =
                                        it.trim() to updatedHeaders[index].second
                                    update(
                                        when (config) {
                                            is McpServerConfig.SseTransportServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )
                                        }
                                    )
                                },
                                label = { Text(stringResource(R.string.setting_mcp_page_header_name)) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text(stringResource(R.string.setting_mcp_page_header_name_placeholder)) }
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = headerValue,
                                onValueChange = {
                                    headerValue = it
                                    val updatedHeaders =
                                        config.commonOptions.headers.toMutableList()
                                    updatedHeaders[index] = updatedHeaders[index].first to it.trim()
                                    update(
                                        when (config) {
                                            is McpServerConfig.SseTransportServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )
                                        }
                                    )
                                },
                                label = { Text(stringResource(R.string.setting_mcp_page_header_value)) },
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = if (headerValueVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { headerValueVisible = !headerValueVisible }) {
                                        Icon(
                                            if (headerValueVisible) HugeIcons.ViewOff else HugeIcons.View,
                                            contentDescription = null
                                        )
                                    }
                                },
                                placeholder = { Text(stringResource(R.string.setting_mcp_page_header_value_placeholder)) }
                            )
                        }
                        IconButton(onClick = {
                            val updatedHeaders = config.commonOptions.headers.toMutableList()
                            updatedHeaders.removeAt(index)
                            update(
                                when (config) {
                                    is McpServerConfig.SseTransportServer -> config.copy(
                                        commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                    )

                                    is McpServerConfig.StreamableHTTPServer -> config.copy(
                                        commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                    )
                                }
                            )
                        }) {
                            Icon(
                                HugeIcons.Delete01,
                                contentDescription = stringResource(R.string.setting_mcp_page_delete_header)
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        val updatedHeaders = config.commonOptions.headers.toMutableList()
                        updatedHeaders.add("" to "")
                        update(
                            when (config) {
                                is McpServerConfig.SseTransportServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                )

                                is McpServerConfig.StreamableHTTPServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                )
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        HugeIcons.Add01,
                        contentDescription = stringResource(R.string.setting_mcp_page_add_header)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.setting_mcp_page_add_header))
                }
            }
        }
    }
}

@Composable
private fun McpToolsConfigure(
    config: McpServerConfig,
    onToolChange: (McpTool) -> Unit,
    toolRuntime: Map<String, ToolRuntimeSetting>,
    onRuntimeChange: (name: String, setting: ToolRuntimeSetting) -> Unit,
) {
    val mcpManager = koinInject<McpManager>()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + FabStripHeight),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (mcpManager.getClient(config) == null) {
            item {
                Text(stringResource(R.string.setting_mcp_page_tools_unavailable_message))
            }
        }
        items(config.commonOptions.tools) { tool ->
            val runtimeKey = mcpToolName(config, tool)
            McpToolCard(
                tool = tool,
                onEnableChange = { onToolChange(tool.copy(enable = it)) },
                onNeedsApprovalChange = { onToolChange(tool.copy(needsApproval = it)) },
                onTypeChange = { onToolChange(tool.copy(type = it)) },
                runtimeSetting = toolRuntime.runtimeSetting(runtimeKey),
                onRuntimeChange = { setting -> onRuntimeChange(runtimeKey, setting) },
            )
        }
    }
}

/**
 * MCP 工具在请求里叫 `mcp__<服务器名>__<工具名>`，运行设置也按这个名字存。
 * 名字与 ChatToolFactory 注册时用的拼法一致，改名时两边要一起改。
 */
private fun mcpToolName(config: McpServerConfig, tool: McpTool): String =
    "mcp__${config.commonOptions.name}__${tool.name}"

@Composable
private fun McpToolCard(
    tool: McpTool,
    onEnableChange: (Boolean) -> Unit,
    onNeedsApprovalChange: (Boolean) -> Unit,
    onTypeChange: (McpToolType) -> Unit,
    runtimeSetting: ToolRuntimeSetting,
    onRuntimeChange: (ToolRuntimeSetting) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var showRuntime by remember { mutableStateOf(false) }
    val arrowRotation by motionFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "mcpToolExpandArrow",
    )
    Card(
        colors = CardDefaults.cardColors(
            containerColor = CustomColors.listItemColors.containerColor
        )
    ) {
        Column(
            modifier = Modifier
                .motionContentSize()
                .fillMaxWidth()
                .padding(8.dp),
        ) {
            // 第一行：工具名字和3个按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 类型一眼可见：收起状态下也能判断这个工具的结果会不会被回传
                Tag(type = if (tool.type == McpToolType.READ) TagType.INFO else TagType.DEFAULT) {
                    Text(
                        text = stringResource(
                            if (tool.type == McpToolType.READ) R.string.setting_mcp_tool_type_read
                            else R.string.setting_mcp_tool_type_write
                        ),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                // 需要审批开关
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_mcp_page_needs_approval),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Switch(
                        trackColorUnchecked = glassColor(MaterialTheme.colorScheme.surfaceVariant),
                        checked = tool.needsApproval,
                        onCheckedChange = onNeedsApprovalChange,
                        size = SwitchSize.Small
                    )
                }
                // 启用开关
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_mcp_page_enable),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Switch(
                        trackColorUnchecked = glassColor(MaterialTheme.colorScheme.surfaceVariant),
                        checked = tool.enable,
                        onCheckedChange = onEnableChange,
                        size = SwitchSize.Small
                    )
                }
                // 展开/收起按钮
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = HugeIcons.ArrowDown01,
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(arrowRotation)
                    )
                }
            }
            // 展开后显示类型、描述和参数
            MotionExpandCollapseWhen(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                Text(stringResource(R.string.setting_mcp_tool_type))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    McpToolType.entries.forEachIndexed { index, type ->
                        SegmentedButton(
                            selected = tool.type == type,
                            onClick = { onTypeChange(type) },
                            shape = SegmentedButtonDefaults.itemShape(index, McpToolType.entries.size),
                            colors = glassSegmentedButtonColors(),
                        ) {
                            Text(
                                stringResource(
                                    if (type == McpToolType.READ) R.string.setting_mcp_tool_type_read
                                    else R.string.setting_mcp_tool_type_write
                                )
                            )
                        }
                    }
                }
                // 描述
                if (!tool.description.isNullOrBlank()) {
                    Text(
                        text = tool.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
                // 参数标签
                tool.inputSchema?.let { it as? InputSchema.Obj }?.let { schema ->
                    if (schema.properties.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            schema.properties.forEach { (key, _) ->
                                Tag(
                                    type = if (schema.required?.contains(key) == true) TagType.INFO else TagType.DEFAULT
                                ) {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
                // 运行设置：回传、限流，和工作区工具共用同一个抽屉
                OutlinedButton(
                    onClick = { showRuntime = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = HugeIcons.Settings03,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.tool_runtime_entry))
                }
                val badge = runtimeBadge(runtimeSetting)
                if (badge != null) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                }
            }
        }
    }

    ToolRuntimeSheet(
        visible = showRuntime,
        toolName = mcpToolNameForDisplay(tool),
        setting = runtimeSetting,
        onSettingChange = onRuntimeChange,
        onDismiss = { showRuntime = false },
    )
}

/** 抽屉标题只显示工具本名，`mcp__server__` 前缀对用户没有意义。 */
private fun mcpToolNameForDisplay(tool: McpTool): String = tool.name

/** 收起来的卡片上也能看出这个工具被改过什么。 */
@Composable
private fun runtimeBadge(setting: ToolRuntimeSetting): String? {
    val parts = buildList {
        if (setting.returnDetails == false) add(stringResource(R.string.tool_runtime_badge_no_details))
        if (setting.minRounds > ToolRuntimeSetting.MIN_ROUNDS) add("1/${setting.minRounds}")
    }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private fun isValidMcpName(name: String): Boolean {
    return name.isEmpty() || name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
}

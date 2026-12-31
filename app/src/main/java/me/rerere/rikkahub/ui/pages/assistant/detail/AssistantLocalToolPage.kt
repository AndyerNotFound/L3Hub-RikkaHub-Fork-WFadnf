package me.rerere.rikkahub.ui.pages.assistant.detail

import android.Manifest
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import me.rerere.rikkahub.ui.components.dock.PageDockClearance
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.ToolRuntimeChoice
import me.rerere.rikkahub.ui.components.ui.ToolRuntimeSheet
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Calendar03
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.ChartLineData01
import me.rerere.hugeicons.stroke.ClipboardPaste
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Flowchart01
import me.rerere.hugeicons.stroke.JavaScript
import me.rerere.hugeicons.stroke.MessageQuestion
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Tap01
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.toolNames
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.runtimeSetting
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import me.rerere.rikkahub.phoneuse.isFloatingChatWindowOn
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.permission.PermissionInfo
import me.rerere.rikkahub.ui.components.ui.permission.PermissionManager
import me.rerere.rikkahub.ui.components.ui.permission.rememberPermissionState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.hasUsageStatsPermission
import me.rerere.rikkahub.utils.openAccessibilitySettings
import me.rerere.rikkahub.utils.openUsageAccessSettings
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

internal class LocalToolToggle(
    @StringRes val phoneWarning: Int?,
    val toggle: (LocalToolOption, Boolean) -> Unit,
)

/** 聊天和助手设置共用权限检查；只把这次点选的工具交给各自的设置写入路径。 */
@Composable
internal fun rememberLocalToolToggleGuard(
    onUpdate: ((Assistant) -> Assistant) -> Unit,
): LocalToolToggle {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val navController = LocalNavController.current
    val settingsStore: SettingsStore = koinInject()
    val phoneUseManager: PhoneUseManager = koinInject()
    val phoneUseServiceOn = phoneUseManager.controller.collectAsStateWithLifecycle().value != null
    // 系统设置里勾选着但服务没连上：被系统停掉了，要关掉重开。从系统设置回来时重新读
    var phoneUseCheckedInSystem by remember { mutableStateOf(isPhoneUseCheckedInSystem(context)) }
    LifecycleResumeEffect(Unit) {
        phoneUseCheckedInSystem = isPhoneUseCheckedInSystem(context)
        onPauseOrDispose {}
    }
    val phoneUseServiceStopped = !phoneUseServiceOn && phoneUseCheckedInSystem
    val permissionRequiredText =
        stringResource(R.string.assistant_page_local_tools_screen_time_permission_required)
    val floatingWindowRequiredText =
        stringResource(R.string.assistant_page_local_tools_phone_use_floating_window_required)
    val enableServiceText = stringResource(R.string.assistant_page_local_tools_phone_use_enable_service)
    val restartServiceText = stringResource(R.string.assistant_page_local_tools_phone_use_restart_service)

    val calendarPermissionState = rememberPermissionState(
        permissions = setOf(
            PermissionInfo(
                permission = Manifest.permission.READ_CALENDAR,
                displayName = { Text(stringResource(R.string.permission_calendar_read)) },
                usage = { Text(stringResource(R.string.permission_calendar_read_desc)) },
                required = true
            ),
            PermissionInfo(
                permission = Manifest.permission.WRITE_CALENDAR,
                displayName = { Text(stringResource(R.string.permission_calendar_write)) },
                usage = { Text(stringResource(R.string.permission_calendar_write_desc)) },
                required = true
            ),
        )
    )
    PermissionManager(permissionState = calendarPermissionState)

    fun toggleLocalTool(option: LocalToolOption, enabled: Boolean) {
        // 没有悬浮窗就看不到 AI 在做什么、也不方便随时停下，先去把它打开，这次不开启工具
        if (enabled && option == LocalToolOption.PhoneUse &&
            !isFloatingChatWindowOn(context, settingsStore.settingsFlow.value)
        ) {
            toaster.show(message = floatingWindowRequiredText, type = ToastType.Warning)
            navController.navigate(Screen.SettingPreferencesNotification)
            return
        }
        // 无障碍服务还没开时带用户去系统设置，开关照常打开，开完服务就能用
        if (enabled && option == LocalToolOption.PhoneUse && !phoneUseServiceOn) {
            toaster.show(
                message = if (phoneUseServiceStopped) restartServiceText else enableServiceText,
                type = ToastType.Warning,
            )
            context.openAccessibilitySettings()
        }
        if (enabled && option == LocalToolOption.ScreenTime && !context.hasUsageStatsPermission()) {
            toaster.show(message = permissionRequiredText, type = ToastType.Warning)
            context.openUsageAccessSettings()
        }
        if (enabled && option == LocalToolOption.Calendar && !calendarPermissionState.allPermissionsGranted) {
            calendarPermissionState.requestPermissions()
            return
        }
        onUpdate { current ->
            val tools = current.localTools
            when {
                enabled == (option in tools) -> current
                enabled -> current.copy(localTools = tools + option)
                else -> current.copy(localTools = tools.filterNot { it == option })
            }
        }
    }
    return LocalToolToggle(
        phoneWarning = when {
            phoneUseServiceOn -> null
            phoneUseServiceStopped -> R.string.assistant_page_local_tools_phone_use_service_stopped
            else -> R.string.assistant_page_local_tools_phone_use_service_off
        },
        toggle = ::toggleLocalTool,
    )
}

@Composable
fun AssistantLocalToolPage(id: String, embedded: Boolean = false) {
    val vm: AssistantDetailVM = koinViewModel(
        key = "assistant-detail-$id",
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    if (embedded) {
        AssistantLocalToolContent(
            innerPadding = PaddingValues(top = 8.dp),
            assistant = assistant,
            onUpdate = { vm.update(it) }
        )
        return
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_page_tab_local_tools))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.pageContainerColor,
    ) { innerPadding ->
        AssistantLocalToolContent(
            innerPadding = innerPadding.viewport,
            assistant = assistant,
            onUpdate = { vm.update(it) }
        )
    }
}

@Composable
private fun AssistantLocalToolContent(
    innerPadding: PaddingValues,
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit
) {
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    // 长按本地工具打开运行设置抽屉；null 表示关着
    var runtimeTool by remember { mutableStateOf<String?>(null) }
    var runtimeToolShown by remember { mutableStateOf<String?>(null) }
    var runtimeChoices by remember { mutableStateOf<List<ToolRuntimeChoice>>(emptyList()) }
    LaunchedEffect(runtimeTool) { if (runtimeTool != null) runtimeToolShown = runtimeTool }
    val scope = rememberCoroutineScope()
    val toolRuntime = settings.toolRuntime
    val subAgentRuntimeLabels = listOf(
        stringResource(R.string.assistant_page_local_tools_sub_agent_send),
        stringResource(R.string.assistant_page_local_tools_sub_agent_stop),
        stringResource(R.string.assistant_page_local_tools_sub_agent_patch),
        stringResource(R.string.assistant_page_local_tools_sub_agent_review),
    )
    fun openRuntime(option: LocalToolOption) {
        val names = option.toolNames()
        // 一组工具列出来供切换；只有一个时那一行不出现
        val labels = if (option == LocalToolOption.SubAgent) subAgentRuntimeLabels else emptyList()
        runtimeChoices = names.mapIndexed { index, name ->
            ToolRuntimeChoice(name = name, label = labels.getOrElse(index) { name })
        }
        runtimeTool = names.firstOrNull() ?: return
    }
    fun saveRuntime(name: String, setting: ToolRuntimeSetting) {
        scope.launch {
            settingsStore.update { latest ->
                latest.copy(toolRuntime = latest.toolRuntime + (name to setting.normalized()))
            }
        }
    }
    val guard = rememberLocalToolToggleGuard { change -> onUpdate(change(assistant)) }
    val toggleLocalTool = guard.toggle

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp + PageDockClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CardGroup {
            localToolSwitchItem(
                checked = LocalToolOption.JavascriptEngine in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.JavascriptEngine, it) },
                onLongClick = { openRuntime(LocalToolOption.JavascriptEngine) },
                icon = HugeIcons.JavaScript,
                title = R.string.assistant_page_local_tools_javascript_engine_title,
                description = R.string.assistant_page_local_tools_javascript_engine_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.TimeInfo in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.TimeInfo, it) },
                onLongClick = { openRuntime(LocalToolOption.TimeInfo) },
                icon = HugeIcons.Clock01,
                title = R.string.assistant_page_local_tools_time_info_title,
                description = R.string.assistant_page_local_tools_time_info_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.Clipboard in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.Clipboard, it) },
                onLongClick = { openRuntime(LocalToolOption.Clipboard) },
                icon = HugeIcons.ClipboardPaste,
                title = R.string.assistant_page_local_tools_clipboard_title,
                description = R.string.assistant_page_local_tools_clipboard_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.Tts in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.Tts, it) },
                onLongClick = { openRuntime(LocalToolOption.Tts) },
                icon = HugeIcons.VolumeHigh,
                title = R.string.assistant_page_local_tools_tts_title,
                description = R.string.assistant_page_local_tools_tts_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.AskUser in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.AskUser, it) },
                onLongClick = { openRuntime(LocalToolOption.AskUser) },
                icon = HugeIcons.MessageQuestion,
                title = R.string.assistant_page_local_tools_ask_user_title,
                description = R.string.assistant_page_local_tools_ask_user_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.ScreenTime in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.ScreenTime, it) },
                onLongClick = { openRuntime(LocalToolOption.ScreenTime) },
                icon = HugeIcons.SmartPhone01,
                title = R.string.assistant_page_local_tools_screen_time_title,
                description = R.string.assistant_page_local_tools_screen_time_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.Calendar in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.Calendar, it) },
                onLongClick = { openRuntime(LocalToolOption.Calendar) },
                icon = HugeIcons.Calendar03,
                title = R.string.assistant_page_local_tools_calendar_title,
                description = R.string.assistant_page_local_tools_calendar_desc,
            )
            localToolSwitchItem(
                checked = LocalToolOption.ChartDisplay in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.ChartDisplay, it) },
                onLongClick = { openRuntime(LocalToolOption.ChartDisplay) },
                icon = HugeIcons.ChartLineData01,
                title = R.string.assistant_page_local_tools_chart_display_title,
                description = R.string.assistant_page_local_tools_chart_display_desc,
            )
            // 只有 github 渠道的 Android 11 及以上才有
            if (PhoneUseManager.isSupported) {
                phoneUseSwitchItem(
                    checked = LocalToolOption.PhoneUse in assistant.localTools,
                    onCheckedChange = { toggleLocalTool(LocalToolOption.PhoneUse, it) },
                    icon = HugeIcons.Tap01,
                    title = R.string.assistant_page_local_tools_phone_use_title,
                    onLongClick = { openRuntime(LocalToolOption.PhoneUse) },
                ) {
                    Text(stringResource(R.string.assistant_page_local_tools_phone_use_desc))
                    // 开了工具但服务没开时模型调用会直接报错，在这里说明原因；
                    // 服务被系统停掉时系统设置里仍显示开启，分开说明怎么救回来
                    if (LocalToolOption.PhoneUse in assistant.localTools && guard.phoneWarning != null) {
                        Text(stringResource(guard.phoneWarning), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            // 子代理四件套：发送（拉起/中断/插话/排队）、停止、接着打、按搜索回读；长按可设置回传详情
            localToolSwitchItem(
                checked = LocalToolOption.SubAgent in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.SubAgent, it) },
                onLongClick = { openRuntime(LocalToolOption.SubAgent) },
                icon = HugeIcons.Flowchart01,
                title = R.string.assistant_page_local_tools_sub_agent_title,
                description = R.string.assistant_page_local_tools_sub_agent_desc,
            )
            // 任务清单：只发当前进行中的那一项，关掉后工具和清单提醒都不进请求
            localToolSwitchItem(
                checked = LocalToolOption.Todo in assistant.localTools,
                onCheckedChange = { toggleLocalTool(LocalToolOption.Todo, it) },
                onLongClick = { openRuntime(LocalToolOption.Todo) },
                icon = HugeIcons.CheckList,
                title = R.string.assistant_page_local_tools_todo_title,
                description = R.string.assistant_page_local_tools_todo_desc,
            )
        }
    }

    // 收起动画期间 runtimeTool 已经是 null，用最后展示过的那个把退场演完
    runtimeToolShown?.let { tool ->
        ToolRuntimeSheet(
            visible = runtimeTool != null,
            toolName = tool,
            setting = toolRuntime.runtimeSetting(tool),
            onSettingChange = { saveRuntime(tool, it) },
            choices = runtimeChoices,
            onSelectTool = { runtimeTool = it },
            onDismiss = { runtimeTool = null },
        )
    }

}

/**
 * 本地工具的开关项：图标底色跟着开关状态走（沿用旧版圆形底图标的配色），
 * 开关仍走 switchItem，「开关类型」可配置功能原样保留。
 */
private fun CardGroupScope.localToolSwitchItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    @StringRes title: Int,
    @StringRes description: Int,
    onLongClick: (() -> Unit)? = null,
) = switchItem(
    checked = checked,
    onCheckedChange = onCheckedChange,
    onLongClick = onLongClick,
    leadingContent = {
        CardGroupIcon(
            icon = icon,
            containerColor = if (checked) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (checked) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    },
    headlineContent = { Text(stringResource(title)) },
    supportingContent = { Text(stringResource(description)) },
)

/**
 * 屏幕使用那项的说明要在服务没开时补一行错误，说明位得吃可组合内容，
 * 所以说明整块由调用方给，行本身仍走 switchItem。
 */
private fun CardGroupScope.phoneUseSwitchItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    @StringRes title: Int,
    onLongClick: (() -> Unit)? = null,
    supporting: @Composable () -> Unit,
) = switchItem(
    checked = checked,
    onCheckedChange = onCheckedChange,
    onLongClick = onLongClick,
    leadingContent = {
        CardGroupIcon(
            icon = icon,
            containerColor = if (checked) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (checked) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    },
    headlineContent = { Text(stringResource(title)) },
    supportingContent = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            supporting()
        }
    },
)

package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.sheet.SheetDetent
import me.rerere.ai.core.ResultQueryMode
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.WorkspaceToolMode
import me.rerere.ui.components.SaltModalSheet

/** 子代理那组工具共用一个抽屉时，顶部列出来供切换的一项。 */
data class ToolRuntimeChoice(
    val name: String,
    val label: String,
)

/**
 * 单个工具的运行设置抽屉：状态模式、回传、调用频率、结果查询方式。
 *
 * 高度吃满整屏（[SheetDetent.Large]），Salt 自己按 `contentInsets` 的顶部安全区让开状态栏，
 * 所以内容不需要再补 statusBarsPadding。改动即时上报，调用方负责落库。
 *
 * 状态模式只有工作区工具才有（[mode] 为 null 时整段不出现）；其余三项对本地、MCP、子代理工具同样适用。
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun ToolRuntimeSheet(
    visible: Boolean,
    toolName: String,
    setting: ToolRuntimeSetting,
    onSettingChange: (ToolRuntimeSetting) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    mode: WorkspaceToolMode? = null,
    onModeChange: ((WorkspaceToolMode) -> Unit)? = null,
    choices: List<ToolRuntimeChoice> = emptyList(),
    onSelectTool: ((String) -> Unit)? = null,
) {
    // 抽屉收起动画期间 toolName 会换成下一个/上一个工具，标题要留住最后一个真正展示的名字。
    // 写在 effect 里：组合过程中回写状态会让这一帧多跑一次
    var shownName by remember { mutableStateOf(toolName) }
    LaunchedEffect(toolName) { shownName = toolName }

    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = shownName,
        modifier = modifier,
        detents = listOf(SheetDetent.Large),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (choices.size > 1 && onSelectTool != null) {
                ChoiceRow(choices = choices, selected = toolName, onSelect = onSelectTool)
            }

            if (mode != null && onModeChange != null) {
                Section(
                    title = stringResource(R.string.tool_runtime_mode_title),
                    description = stringResource(R.string.tool_runtime_mode_desc),
                ) {
                    ConnectedChoiceButtons(
                        options = WorkspaceToolMode.entries,
                        selected = mode,
                        onSelect = onModeChange,
                    ) { option, selected ->
                        ConnectedChoiceLabel(text = option.label(), selected = selected)
                    }
                }
            }

            Section(
                title = stringResource(R.string.tool_runtime_return_details_title),
                description = stringResource(R.string.tool_runtime_return_details_desc),
            ) {
                CardGroup {
                    switchItem(
                        checked = setting.returnDetails != false,
                        onCheckedChange = { enabled ->
                            onSettingChange(
                                setting.copy(returnDetails = if (enabled) null else false)
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.tool_runtime_return_details_switch)) },
                        supportingContent = {
                            Text(
                                stringResource(
                                    if (setting.returnDetails == false) {
                                        R.string.tool_runtime_return_details_off
                                    } else {
                                        R.string.tool_runtime_return_details_follow
                                    }
                                )
                            )
                        },
                    )
                }
            }

            Section(
                title = stringResource(R.string.tool_runtime_rate_limit_title),
                description = stringResource(R.string.tool_runtime_rate_limit_desc),
            ) {
                CardGroup {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.tool_runtime_rate_limit_value, setting.minRounds)) },
                        supportingContent = {
                            Text(
                                stringResource(
                                    R.string.tool_runtime_rate_limit_hint,
                                    setting.minRounds,
                                    toolName,
                                )
                            )
                        },
                    ) {
                        NumberSlider(
                            value = setting.minRounds,
                            onValueChange = { rounds ->
                                onSettingChange(setting.copy(minRounds = rounds))
                            },
                            valueRange = ToolRuntimeSetting.ROUND_RANGE,
                        )
                    }
                }
            }

            Section(
                title = stringResource(R.string.tool_runtime_result_modes_title),
                description = stringResource(R.string.tool_runtime_result_modes_desc),
            ) {
                ConnectedMultiChoiceButtons(
                    options = ResultQueryMode.displayOrder,
                    selected = setting.resultModes.orEmpty(),
                    onToggle = { option, checked ->
                        val current = setting.resultModes.orEmpty()
                        onSettingChange(
                            setting.copy(
                                resultModes = if (checked) current + option else current - option
                            )
                        )
                    },
                ) { option, selected ->
                    ConnectedChoiceLabel(text = option.label(), selected = selected)
                }
            }
        }
    }
}

@Composable
private fun Section(
    title: String,
    description: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

@Composable
private fun ChoiceRow(
    choices: List<ToolRuntimeChoice>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    ConnectedChoiceButtons(
        options = choices,
        selected = choices.firstOrNull { it.name == selected } ?: choices.first(),
        onSelect = { onSelect(it.name) },
    ) { choice, active ->
        ConnectedChoiceLabel(text = choice.label, selected = active)
    }
}

@Composable
private fun WorkspaceToolMode.label(): String = stringResource(
    when (this) {
        WorkspaceToolMode.DISABLED -> R.string.workspace_detail_tool_mode_disabled
        WorkspaceToolMode.APPROVAL -> R.string.workspace_detail_tool_mode_approval
        WorkspaceToolMode.AUTO -> R.string.workspace_detail_tool_mode_auto
    }
)

@Composable
private fun ResultQueryMode.label(): String = stringResource(
    when (this) {
        ResultQueryMode.LINE_RANGE -> R.string.tool_runtime_mode_line_range
        ResultQueryMode.FIELD_MATCH -> R.string.tool_runtime_mode_field_match
        ResultQueryMode.REGEX_MATCH -> R.string.tool_runtime_mode_regex_match
    }
)

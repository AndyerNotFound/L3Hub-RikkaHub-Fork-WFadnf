package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.FileView
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.WorkspaceFileWriteToolNames
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.WorkspaceToolMode
import me.rerere.rikkahub.data.model.runtimeSetting
import me.rerere.rikkahub.data.model.toolMode
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupTip
import me.rerere.rikkahub.ui.theme.extendColors
import me.rerere.rikkahub.ui.theme.motionColorAsState

/**
 * 工作区工具三态：点击整行在 关闭 → 需审批 → 免审批 之间循环，长按打开运行设置抽屉。
 *
 * 安全页里的独立分区，与 WorkspaceSecurityCard 分开文件，避免详情页继续变长。
 */
@Composable
internal fun WorkspaceToolModeCard(
    workspace: WorkspaceEntity,
    onCycleToolMode: (String) -> Unit,
    onLongPressTool: (String) -> Unit,
) {
    val modes = remember(workspace.toolApprovals) { workspace.toolModes() }
    val runtime = remember(workspace.toolRuntime) { workspace.toolRuntimeSettings() }
    val fileWriteTools = workspace.capabilities().fileWriteTools
    val tools = workspaceToolItems().filter { (name) ->
        fileWriteTools || name !in WorkspaceFileWriteToolNames
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        CardGroupTip(stringResource(R.string.workspace_detail_tool_approval_mode_hint))
        CardGroupTip(stringResource(R.string.tool_runtime_long_press_hint))
        CardGroup(title = { Text(stringResource(R.string.workspace_detail_tool_approval)) }) {
            tools.forEach { (toolName, label, icon) ->
                val mode = modes.toolMode(toolName)
                val setting = runtime.runtimeSetting(toolName)
                item(
                    onClick = { onCycleToolMode(toolName) },
                    onLongClick = { onLongPressTool(toolName) },
                    supportingContent = {
                        Text(
                            text = toolName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingContent = { CardGroupIcon(icon) },
                    headlineContent = { Text(label) },
                    trailingContent = { WorkspaceToolModeIndicator(mode, setting) },
                )
            }
        }
    }
}

@Composable
private fun WorkspaceToolModeIndicator(mode: WorkspaceToolMode, setting: ToolRuntimeSetting) {
    val (label, color) = when (mode) {
        WorkspaceToolMode.DISABLED -> R.string.workspace_detail_tool_mode_disabled to
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        WorkspaceToolMode.APPROVAL -> R.string.workspace_detail_tool_mode_approval to Color(0xFFE0A800)
        WorkspaceToolMode.AUTO -> R.string.workspace_detail_tool_mode_auto to MaterialTheme.extendColors.green6
    }
    val dotColor by motionColorAsState(color, label = "workspaceToolMode")
    // 运行设置改过的工具在状态后面挂一行小字，不必再长按进去才知道自己被限流或关了回传
    val badge = buildList {
        if (setting.returnDetails == false) add(stringResource(R.string.tool_runtime_badge_no_details))
        if (setting.minRounds > ToolRuntimeSetting.MIN_ROUNDS) add("1/${setting.minRounds}")
        val modes = setting.resultModes.orEmpty()
        if (modes.isNotEmpty()) add(stringResource(R.string.tool_runtime_badge_modes, modes.size))
    }
    Column(
        modifier = Modifier.widthIn(max = 120.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(dotColor, CircleShape))
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badge.isNotEmpty()) {
            Text(
                text = badge.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun workspaceToolItems() = listOf(
    Triple("workspace_read_file", stringResource(R.string.workspace_detail_tool_read_file), HugeIcons.FileView),
    Triple("workspace_list", stringResource(R.string.workspace_detail_tool_list), HugeIcons.Folder01),
    Triple("workspace_glob", stringResource(R.string.workspace_detail_tool_glob), HugeIcons.File02),
    Triple("workspace_grep", stringResource(R.string.workspace_detail_tool_grep), HugeIcons.Search01),
    Triple("workspace_write_file", stringResource(R.string.workspace_detail_tool_write_file), HugeIcons.PencilEdit01),
    Triple("workspace_edit_file", stringResource(R.string.workspace_detail_tool_edit_file), HugeIcons.FileEdit),
    Triple("workspace_apply_patch", stringResource(R.string.workspace_detail_tool_apply_patch), HugeIcons.Wrench01),
    Triple("workspace_git", stringResource(R.string.workspace_detail_tool_git), HugeIcons.Package01),
    Triple("workspace_test", stringResource(R.string.workspace_detail_tool_test), HugeIcons.Tick01),
    Triple("workspace_repo_map", stringResource(R.string.workspace_detail_tool_repo_map), HugeIcons.Book01),
    Triple("workspace_shell", stringResource(R.string.workspace_detail_tool_shell), HugeIcons.ComputerTerminal01),
)

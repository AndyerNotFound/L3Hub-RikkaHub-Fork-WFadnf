package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.FileEdit
import me.rerere.hugeicons.stroke.FileView
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.workspace.AgentMdFile
import me.rerere.rikkahub.data.workspace.AgentMdSource
import me.rerere.rikkahub.data.workspace.agentMdDirectory
import me.rerere.rikkahub.data.workspace.fitsAgentMdLimit
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.AnchoredActionMenu
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.animatedItem
import me.rerere.rikkahub.ui.components.ui.animatedSwitchItem
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss

@Composable
internal fun WorkspaceAgentMdCard(
    workspace: WorkspaceEntity,
    cwd: String?,
    saving: Boolean,
    vm: WorkspaceDetailVM,
) {
    val file = AgentMdFile.from(workspace.agentMdFile)
    val global = workspace.agentMdOverride.isNotBlank()
    var refresh by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<AgentMdSource?>(null) }
    // 更换目标时同步清掉旧预览。网络读取可取消，切换权限本身不触发 SSH 重连。
    val preview = key(workspace.id, cwd, file, workspace.sshConfig, workspace.shellStatus, workspace.agentMdOverride, refresh) {
        var result by remember { mutableStateOf<AgentMdPreview?>(null) }
        LaunchedEffect(Unit) { result = AgentMdPreview(vm.previewAgentMd(workspace, cwd)) }
        result
    }
    val source = preview?.source
    val injected = workspace.agentMdEnabled && source != null
    val directory = agentMdDirectory(workspace.workspaceDir(), cwd)
    val projectLabel = when {
        preview == null -> stringResource(R.string.workspace_detail_loading)
        directory == null -> stringResource(R.string.workspace_agent_md_invalid)
        source?.path != null -> workspace.displayPath(source.path)
        else -> stringResource(R.string.workspace_agent_md_missing, workspace.displayPath(directory))
    }

    CardGroup(title = { Text(stringResource(R.string.workspace_agent_md_title)) }) {
        item(
            onClick = if (saving) null else ({ menu = true }),
            leadingContent = { CardGroupIcon(HugeIcons.File02) },
            headlineContent = { Text(stringResource(R.string.workspace_agent_md_file)) },
            supportingContent = { Text(file.label()) },
            trailingContent = {
                Box {
                    Icon(HugeIcons.ArrowDown01, null)
                    if (menu) {
                        AnchoredActionMenu(onDismissRequest = { menu = false }) { afterDismiss ->
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                AgentMdFile.entries.forEach { candidate ->
                                    ActionMenuItem(
                                        label = candidate.label(),
                                        icon = if (candidate == file) HugeIcons.Tick01 else HugeIcons.File02,
                                        preview = if (candidate == AgentMdFile.AUTO) {
                                            stringResource(R.string.workspace_agent_md_auto_hint)
                                        } else null,
                                    ) {
                                        afterDismiss { if (candidate != file) vm.setAgentMdFile(candidate) }
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
        animatedItem(
            visible = { !global },
            onClick = if (source?.path != null) ({ viewing = source }) else null,
            leadingContent = { CardGroupIcon(HugeIcons.FileView) },
            headlineContent = { Text(stringResource(R.string.workspace_agent_md_source)) },
            supportingContent = { Text(projectLabel) },
            trailingContent = {
                IconButton(onClick = { refresh++ }, enabled = preview != null && !saving) {
                    Icon(HugeIcons.Refresh01, stringResource(R.string.refresh))
                }
            },
        )
        item(
            onClick = if (saving) null else ({ editing = true }),
            leadingContent = { CardGroupIcon(HugeIcons.PencilEdit01) },
            headlineContent = { Text(stringResource(R.string.workspace_agent_md_global)) },
            supportingContent = {
                val hint = if (global) R.string.workspace_agent_md_global_active else R.string.workspace_agent_md_global_hint
                Text(stringResource(hint))
            },
        )
        switchItem(
            checked = injected,
            enabled = !saving && source != null,
            onCheckedChange = vm::setAgentMdEnabled,
            leadingContent = { CardGroupIcon(HugeIcons.AiMagic) },
            headlineContent = { Text(stringResource(R.string.workspace_agent_md_inject)) },
            supportingContent = if (global) null else ({ Text(stringResource(R.string.workspace_agent_md_project_hint)) }),
        )
        animatedSwitchItem(
            visible = { injected && global },
            checked = injected && global && workspace.agentMdAllowEdit,
            enabled = !saving && injected && global,
            onCheckedChange = vm::setAgentMdAllowEdit,
            leadingContent = { CardGroupIcon(HugeIcons.FileEdit) },
            headlineContent = { Text(stringResource(R.string.workspace_agent_md_edit)) },
            supportingContent = { Text(stringResource(R.string.workspace_agent_md_edit_hint)) },
        )
        animatedSwitchItem(
            visible = { !global },
            checked = workspace.agentMdGitIgnore,
            enabled = !saving && !global && (source?.path != null || workspace.agentMdGitIgnore),
            onCheckedChange = { vm.setAgentMdGitIgnore(it, cwd) },
            leadingContent = { CardGroupIcon(HugeIcons.GitFork) },
            headlineContent = { Text(stringResource(R.string.workspace_agent_md_ignore)) },
            supportingContent = { Text(stringResource(R.string.workspace_agent_md_ignore_hint)) },
        )
    }

    if (editing) {
        AgentMdEditor(workspace.agentMdOverride, saving, vm, onClose = { editing = false })
    }
    viewing?.let { document ->
        AnimatedAlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(stringResource(R.string.workspace_agent_md_source)) },
            text = {
                SelectionContainer {
                    Text(
                        text = document.content,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        fontFamily = FontFamily.Monospace,
                    )
                }
            },
            confirmButton = {
                val dismiss = rememberDialogDismiss()
                TextButton(onClick = { dismiss { viewing = null } }) { Text(stringResource(R.string.common_confirm)) }
            },
        )
    }
}

private data class AgentMdPreview(val source: AgentMdSource?)

@Composable
private fun AgentMdFile.label(): String = if (this == AgentMdFile.AUTO) {
    stringResource(R.string.workspace_agent_md_auto)
} else names.single()

@Composable
private fun AgentMdEditor(text: String, saving: Boolean, vm: WorkspaceDetailVM, onClose: () -> Unit) {
    // 保留打开时的原文用于并发检查。保存失败时保留草稿，不让后台模型更新冲掉输入。
    val previous = remember { text }
    val draft = remember { TextFieldState(previous) }
    val value = draft.text.toString()
    val valid = remember(value) { value.fitsAgentMdLimit() }
    AnimatedAlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.workspace_agent_md_global)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.workspace_agent_md_global_edit_hint))
                OutlinedTextField(
                    state = draft,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 12),
                    isError = !valid,
                    trailingIcon = if (value.isEmpty()) null else ({
                        IconButton(onClick = { draft.clearText() }, enabled = !saving) {
                            Icon(HugeIcons.Cancel01, stringResource(R.string.clear))
                        }
                    }),
                    supportingText = if (valid) null else ({ Text(stringResource(R.string.workspace_agent_md_limit)) }),
                )
            }
        },
        confirmButton = {
            val dismiss = rememberDialogDismiss()
            TextButton(
                enabled = !saving && valid && value.ifBlank { "" } != previous,
                onClick = { vm.setAgentMdOverride(previous, value) { dismiss(onClose) } },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            val dismiss = rememberDialogDismiss()
            TextButton(onClick = { dismiss(onClose) }, enabled = !saving) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

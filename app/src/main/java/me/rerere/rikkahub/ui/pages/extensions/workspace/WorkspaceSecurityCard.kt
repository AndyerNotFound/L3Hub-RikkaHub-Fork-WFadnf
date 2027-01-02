package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.FingerPrint
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.LocalDialogDismiss
import me.rerere.workspace.WorkspaceCommandRules

/**
 * 工作区安全：两个本地执行开关，加一个本地与 SSH 都可用的路径展示开关，再加命令拦截。
 *
 * - 允许联网 (默认开)：关掉后从这里新启动的进程没有网络。已经在跑的命令/后台任务/终端不受影响，
 *   这里也不去 kill 它们，所以文案只说「之后启动的生效」。
 * - 屏蔽应用私有目录 (默认关)：屏蔽工作区里指向应用私有目录的路径入口，是 PRoot 路径遮蔽与
 *   文件工具检查，不是系统沙箱，文案不承诺无法逃逸。
 * - 路径掩盖 (默认关)：把绑定文件区的根路径显示为 ~/，工具仍还原到真实路径执行。
 * - 拦截命令 (默认关)：每行一条 glob / regex 规则，开关关闭时保留规则但不生效。开启时输入框里
 *   未保存的规则会一起落库，不会按旧规则启用。交互式终端的逐键盘输入不经过这里，文案不把它说成沙箱。
 *
 * 规则输入框用 Material 3 的 state 版 OutlinedTextField（多行、等宽），编辑中的文本和落库值分开：
 * 外部刷新只在没有未保存修改时同步，免得打断正在写的那一行。
 *
 * 开关显示的是落库的值：限制执行的开关先弹确认，确认后才写库；写库失败时页面弹错误、开关保持旧值
 * （由 [saving] 期间的禁用与父级的状态刷新保证），不会出现「显示已改、实际没写进去」。
 */
@Composable
internal fun WorkspaceSecurityCard(
    workspace: WorkspaceEntity,
    saving: Boolean,
    onAllowNetworkChange: (Boolean) -> Unit,
    onPathShieldChange: (Boolean) -> Unit,
    onPathMaskChange: (Boolean) -> Unit,
    /** 第二个参数是输入框当前的规则文本，开启时由调用方先保存再启用 */
    onCommandInterceptEnabledChange: (Boolean, String) -> Unit,
    onCommandInterceptRulesChange: (String) -> Unit,
) {
    var pending by remember { mutableStateOf<SecurityToggle?>(null) }
    val rulesState = remember(workspace.id) { TextFieldState(workspace.commandInterceptRules) }
    var syncedRules by remember(workspace.id) { mutableStateOf(workspace.commandInterceptRules) }
    val draftRules = rulesState.text.toString()
    // 每敲一行就校验一次：语法错的规则不能保存，也不允许带着它去打开开关
    val ruleParse = remember(draftRules) { parseCommandRules(draftRules) }
    val ruleError = ruleParse.exceptionOrNull()?.message
    val ruleCount = ruleParse.getOrDefault(0)

    LaunchedEffect(workspace.commandInterceptRules) {
        // 外部刷新只在输入框没有未保存修改时同步，免得打断正在编辑的规则
        if (rulesState.text.toString() == syncedRules) {
            rulesState.setTextAndPlaceCursorAtEnd(workspace.commandInterceptRules)
        }
        syncedRules = workspace.commandInterceptRules
    }

    CardGroup(
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.workspace_detail_security_title))
                Text(
                    text = stringResource(R.string.workspace_detail_security_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        if (!workspace.isRemote()) {
            switchItem(
                checked = workspace.allowNetwork,
                onCheckedChange = { allowed ->
                    // 打开不用确认; 关闭会掐掉网络, 先说清已在跑的进程不受影响
                    if (allowed) onAllowNetworkChange(true) else pending = SecurityToggle.AllowNetwork
                },
                enabled = !saving,
                supportingContent = { Text(stringResource(R.string.workspace_detail_allow_network_desc)) },
                leadingContent = { CardGroupIcon(HugeIcons.Earth) },
                headlineContent = { Text(stringResource(R.string.workspace_detail_allow_network)) },
            )
            switchItem(
                checked = workspace.pathShieldEnabled,
                onCheckedChange = { enabled ->
                    // 打开会改变文件工具能去的地方, 先确认; 关闭是无害的退回旧行为
                    if (enabled) pending = SecurityToggle.PathShield else onPathShieldChange(false)
                },
                enabled = !saving,
                supportingContent = { Text(stringResource(R.string.workspace_detail_path_shield_desc)) },
                leadingContent = { CardGroupIcon(HugeIcons.ViewOff) },
                headlineContent = { Text(stringResource(R.string.workspace_detail_path_shield)) },
            )
        }
        switchItem(
            checked = workspace.pathMaskEnabled,
            onCheckedChange = onPathMaskChange,
            enabled = !saving,
            supportingContent = { Text(stringResource(R.string.workspace_detail_path_mask_desc)) },
            leadingContent = { CardGroupIcon(HugeIcons.Folder01) },
            headlineContent = { Text(stringResource(R.string.workspace_detail_path_mask)) },
        )
        switchItem(
            checked = workspace.commandInterceptEnabled,
            onCheckedChange = { enabled ->
                if (enabled) {
                    pending = SecurityToggle.CommandIntercept
                } else {
                    onCommandInterceptEnabledChange(false, draftRules)
                }
            },
            // 没有有效规则时也让点：开启会先落库再启用，规则为空/语法错由 repository 抛出来，
            // 页面弹错误对话框说明原因，比一个点不动又没有解释的开关清楚
            enabled = !saving,
            supportingContent = { Text(stringResource(R.string.workspace_detail_command_intercept_desc)) },
            leadingContent = { CardGroupIcon(HugeIcons.FingerPrint) },
            headlineContent = { Text(stringResource(R.string.workspace_detail_command_intercept)) },
        )
        formItem(
            headlineContent = { Text(stringResource(R.string.workspace_detail_command_intercept_rules)) },
            supportingContent = { Text(stringResource(R.string.workspace_detail_command_intercept_rules_desc)) },
        ) {
            OutlinedTextField(
                state = rulesState,
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving,
                isError = ruleError != null,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                label = { Text(stringResource(R.string.workspace_detail_command_intercept_rules_label)) },
                placeholder = { Text("glob:rm -rf *\nregex:\\bgit\\s+push\\b --force") },
                lineLimits = TextFieldLineLimits.MultiLine(
                    minHeightInLines = 4,
                    maxHeightInLines = 10,
                ),
                supportingText = {
                    if (ruleError != null) {
                        Text(stringResource(R.string.workspace_detail_command_intercept_rules_invalid))
                    } else {
                        Text(stringResource(R.string.workspace_detail_command_intercept_rules_count, ruleCount))
                    }
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { onCommandInterceptRulesChange(draftRules) },
                    enabled = !saving &&
                        ruleError == null &&
                        draftRules != workspace.commandInterceptRules,
                ) {
                    Text(stringResource(R.string.workspace_detail_command_intercept_save))
                }
            }
        }
    }

    pending?.let { toggle ->
        val close = { pending = null }
        // 确认后才真正落库; 退场动画由 AnimatedAlertDialog 自己的 dismiss 句柄播放,
        // 所以这里在按钮内部读 LocalDialogDismiss (在弹窗的 composition 里才拿得到)
        val confirm = {
            when (toggle) {
                SecurityToggle.AllowNetwork -> onAllowNetworkChange(false)
                SecurityToggle.PathShield -> onPathShieldChange(true)
                SecurityToggle.CommandIntercept -> onCommandInterceptEnabledChange(true, draftRules)
            }
            pending = null
        }
        AnimatedAlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(toggle.titleRes)) },
            text = { Text(stringResource(toggle.messageRes)) },
            confirmButton = {
                val dismiss = LocalDialogDismiss.current
                TextButton(onClick = { dismiss?.invoke(confirm) ?: confirm() }) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
            dismissButton = {
                val dismiss = LocalDialogDismiss.current
                TextButton(onClick = { dismiss?.invoke(close) ?: close() }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/** 规则语法错误时返回异常；能解析（含只有注释与空行）时返回规则数量。 */
private fun parseCommandRules(text: String): Result<Int> =
    runCatching { WorkspaceCommandRules.validate(text) }

private enum class SecurityToggle(
    @param:StringRes val titleRes: Int,
    @param:StringRes val messageRes: Int,
) {
    AllowNetwork(
        R.string.workspace_detail_allow_network_off_title,
        R.string.workspace_detail_allow_network_off_message,
    ),
    PathShield(
        R.string.workspace_detail_path_shield_on_title,
        R.string.workspace_detail_path_shield_on_message,
    ),
    CommandIntercept(
        R.string.workspace_detail_command_intercept_on_title,
        R.string.workspace_detail_command_intercept_on_message,
    ),
}

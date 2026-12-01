package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Earth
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

/**
 * 工作区安全：两个本地执行开关，加一个本地与 SSH 都可用的路径展示开关。
 *
 * - 允许联网 (默认开)：关掉后从这里新启动的进程没有网络。已经在跑的命令/后台任务/终端不受影响，
 *   这里也不去 kill 它们，所以文案只说「之后启动的生效」。
 * - 屏蔽应用私有目录 (默认关)：屏蔽工作区里指向应用私有目录的路径入口，是 PRoot 路径遮蔽与
 *   文件工具检查，不是系统沙箱，文案不承诺无法逃逸。
 * - 路径掩盖 (默认关)：把绑定文件区的根路径显示为 ~/，工具仍还原到真实路径执行。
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
) {
    var pending by remember { mutableStateOf<SecurityToggle?>(null) }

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
        if (!workspace.isSsh()) {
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
    }

    pending?.let { toggle ->
        val close = { pending = null }
        // 确认后才真正落库; 退场动画由 AnimatedAlertDialog 自己的 dismiss 句柄播放,
        // 所以这里在按钮内部读 LocalDialogDismiss (在弹窗的 composition 里才拿得到)
        val confirm = {
            when (toggle) {
                SecurityToggle.AllowNetwork -> onAllowNetworkChange(false)
                SecurityToggle.PathShield -> onPathShieldChange(true)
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
}

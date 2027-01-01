package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.WorkspaceFolderBinding

@Composable
internal fun ChatWorkspacePwd(
    workspaces: List<WorkspaceEntity>,
    effectiveCwds: Map<String, String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (workspaces.isEmpty()) return
    val multiple = workspaces.size > 1
    val selectLabel = stringResource(R.string.workspace_cwd_select_directory)
    val style = MaterialTheme.typography.labelMedium
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 横滑容器会给子项无限宽。单独约束每项，让长路径保留尾部，也露出下一个工作区。
        val itemWidth = if (multiple) maxWidth * 0.85f else maxWidth
        Row(
            modifier = if (multiple) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            workspaces.forEach { workspace ->
                key(workspace.id) {
                    val cwd = effectiveCwds[workspace.id]
                    val path = remember(workspace, cwd) { WorkspaceFolderBinding.displayDefaultPath(workspace, cwd) }
                    Row(
                        modifier = Modifier
                            .widthIn(max = itemWidth)
                            .clickable(role = Role.Button, onClickLabel = selectLabel) { onSelect(workspace.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (multiple) {
                            Text(
                                text = workspace.name,
                                modifier = Modifier.widthIn(max = itemWidth * 0.35f),
                                style = style,
                                color = colors.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(" · ", style = style, color = colors.onSurfaceVariant, maxLines = 1)
                        }
                        Text(
                            text = path,
                            style = style.copy(textDirection = TextDirection.Ltr),
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                }
            }
        }
    }
}

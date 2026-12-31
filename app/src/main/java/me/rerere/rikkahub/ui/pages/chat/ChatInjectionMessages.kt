package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.style.HorizontalDivider
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.motionFloatAsState

/** 当前助手的配置入口，不是历史消息。即使没有启用项，也可以在这里重新开启。 */
@Composable
internal fun ChatInjectionMessages(
    assistant: Assistant,
    settings: Settings,
    model: Model?,
    customSystemPrompt: String?,
    editable: Boolean,
    toolsExpanded: Boolean,
    onToggleTools: () -> Unit,
    promptsExpanded: Boolean,
    onTogglePrompts: () -> Unit,
    previewState: RequestPreviewUiState,
    onRetry: () -> Unit,
    onUpdate: ((Assistant) -> Assistant) -> Unit,
    onClearOverride: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = if (editable) {
        stringResource(
            R.string.chat_injection_scope,
            assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
        )
    } else null
    Column(modifier.fillMaxWidth()) {
        InjectionMessage(
            icon = HugeIcons.Tools,
            title = stringResource(R.string.chat_injection_tools),
            scope = scope,
            expanded = toolsExpanded,
            onToggle = onToggleTools,
        ) {
            when (previewState) {
                RequestPreviewUiState.Idle, RequestPreviewUiState.Loading -> Text(
                    text = stringResource(R.string.chat_page_details_preview_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is RequestPreviewUiState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.chat_page_details_preview_failed, previewState.message),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.chat_page_notice_retry)) }
                }
                is RequestPreviewUiState.Ready -> Unit
            }
            // 预览依赖模型和 MCP 服务。即使它们不可用，也要能操作本地开关。
            ChatToolInjectionContent(
                assistant = assistant,
                model = model,
                settings = settings,
                preview = (previewState as? RequestPreviewUiState.Ready)?.preview,
                editable = editable,
                onUpdate = onUpdate,
            )
        }
        InjectionMessage(
            icon = HugeIcons.Layers01,
            title = stringResource(R.string.prompt_page_title),
            scope = scope,
            expanded = promptsExpanded,
            onToggle = onTogglePrompts,
        ) {
            ChatPromptInjectionContent(
                assistant = assistant,
                settings = settings,
                customSystemPrompt = customSystemPrompt,
                editable = editable,
                onUpdate = onUpdate,
                onClearOverride = onClearOverride,
            )
        }
    }
}

// 与上下文压缩检查点使用同一种分隔线标题，整行可点，具体卡片仅在展开时组合。
@Composable
private fun InjectionMessage(
    icon: ImageVector,
    title: String,
    scope: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    val angle = motionFloatAsState(if (expanded) 180f else 0f, label = "injectionArrow").value
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(if (expanded) R.string.task_tree_collapse else R.string.task_tree_expand),
                onClick = onToggle,
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = tint)
        Text(title, style = MaterialTheme.typography.labelMedium, color = tint)
        Icon(HugeIcons.ArrowDown01, contentDescription = null, modifier = Modifier.size(16.dp).rotate(angle), tint = tint)
        HorizontalDivider(Modifier.weight(1f))
    }
    MotionExpandCollapse(visible = expanded) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (scope != null) {
                Text(scope, style = MaterialTheme.typography.bodySmall, color = tint)
            }
            content()
        }
    }
}

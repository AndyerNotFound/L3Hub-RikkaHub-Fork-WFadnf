package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.style.OutlinedCard
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog

/** 只保存助手提示。旧会话覆盖独立展示，不能当作编辑初值写回助手。 */
@Composable
internal fun ConversationSystemPromptCard(
    systemPrompt: String,
    activeOverride: String?,
    editable: Boolean,
    onSave: (String) -> Unit,
    onClearOverride: () -> Unit,
) {
    // 大提示词不进 saved state；开关、焦点和收起动画均不触发保存。
    var draft by remember(systemPrompt) { mutableStateOf(systemPrompt) }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (activeOverride != null) {
                LegacyPromptOverride(activeOverride, editable, onClearOverride)
            }
            OutlinedTextField(
                value = if (editable) draft else systemPrompt,
                onValueChange = { draft = it },
                readOnly = !editable,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.assistant_page_system_prompt)) },
                minLines = 3,
                maxLines = 8,
            )
            if (editable) {
                Row(
                    modifier = Modifier.align(Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = { draft = systemPrompt }, enabled = draft != systemPrompt) {
                        Text(stringResource(R.string.cancel))
                    }
                    TextButton(onClick = { onSave(draft) }, enabled = draft != systemPrompt) {
                        Text(stringResource(R.string.chat_page_conversation_system_prompt_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun LegacyPromptOverride(text: String, editable: Boolean, onClear: () -> Unit) {
    var expanded by remember(text) { mutableStateOf(false) }
    var confirming by remember(text, editable) { mutableStateOf(false) }
    Text(
        text = stringResource(R.string.chat_prompt_legacy_override),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TextButton(onClick = { expanded = !expanded }) {
        Text(stringResource(if (expanded) R.string.chat_prompt_collapse_override else R.string.chat_prompt_expand_override))
    }
    MotionExpandCollapse(visible = expanded) {
        Column {
            OutlinedTextField(
                value = text,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.chat_page_conversation_system_prompt)) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 8,
            )
            if (editable) {
                TextButton(onClick = { confirming = true }) {
                    Text(stringResource(R.string.chat_prompt_clear_override))
                }
            }
        }
    }
    if (confirming && editable) {
        AnimatedAlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.chat_prompt_clear_override)) },
            text = { Text(stringResource(R.string.chat_prompt_confirm_clear)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onClear()
                }) { Text(stringResource(R.string.chat_page_conversation_system_prompt_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

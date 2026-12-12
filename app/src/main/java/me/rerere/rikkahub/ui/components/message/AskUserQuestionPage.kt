package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R

/** 一题一个组合身份：退场页仍显示自己的题目与草稿，只有当前页能接收输入。 */
@Composable
internal fun AskUserQuestionPage(
    question: AskUserQuestion,
    index: Int,
    questionCount: Int,
    selected: Set<String>,
    custom: String,
    skipped: Boolean,
    active: Boolean,
    onOptionClick: (AskUserOption) -> Unit,
    onCustomChange: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 题号 + 分组标题：不随表单滚动，与该题一起转场。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.ask_user_question_count, index + 1, questionCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            question.header?.let { header ->
                Spacer(Modifier.width(8.dp))
                Text(
                    text = header,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 滚动状态属于这一题，不能让新题继承旧题的滚动位置。
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState(), enabled = active),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = question.question,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (skipped) {
                Text(
                    text = stringResource(R.string.ask_user_question_skipped),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            question.options.forEach { option ->
                AskUserOptionRow(
                    option = option,
                    selected = option.label in selected,
                    multiSelect = question.multiSelect,
                    enabled = active,
                    onClick = { onOptionClick(option) },
                )
            }
        }

        // 自由输入固定在滚动区下方，但切题时必须与题目同步转场。
        OutlinedTextField(
            value = custom,
            onValueChange = onCustomChange,
            enabled = active,
            placeholder = { Text(stringResource(R.string.ask_user_question_custom_hint)) },
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth(),
            minLines = 1,
            maxLines = 4,
        )
    }
}

@Composable
private fun AskUserOptionRow(
    option: AskUserOption,
    selected: Boolean,
    multiSelect: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (multiSelect) {
                // 点击由外层可点击 Surface 统一处理，避免 Checkbox 冒泡触发两次。
                Checkbox(checked = selected, onCheckedChange = null)
            } else {
                RadioButton(selected = selected, onClick = null)
            }
            Column(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                option.description?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

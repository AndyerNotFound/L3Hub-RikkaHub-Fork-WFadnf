package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ai.ExtensionListItem
import me.rerere.rikkahub.ui.components.ui.cardGroupGap
import me.rerere.rikkahub.ui.components.ui.cardGroupShapes

/** 与扩展管理共用分段开关；这里已经在聊天列表内，不再嵌套 LazyColumn。 */
@Composable
internal fun ChatPromptInjectionContent(
    assistant: Assistant,
    settings: Settings,
    customSystemPrompt: String?,
    editable: Boolean,
    onUpdate: ((Assistant) -> Assistant) -> Unit,
    onClearOverride: () -> Unit,
) {
    ConversationSystemPromptCard(
        systemPrompt = assistant.systemPrompt,
        activeOverride = customSystemPrompt?.takeIf { assistant.allowConversationSystemPrompt && it.isNotBlank() },
        editable = editable,
        onSave = { text -> onUpdate { it.copy(systemPrompt = text) } },
        onClearOverride = onClearOverride,
    )
    ExtensionListItem(
        title = stringResource(R.string.assistant_page_time_reminder),
        description = stringResource(R.string.assistant_page_time_reminder_desc),
        checked = assistant.enableTimeReminder,
        onCheckedChange = { checked -> onUpdate { it.copy(enableTimeReminder = checked) } },
        enabled = editable,
        shapes = cardGroupShapes(index = 0, count = 1),
    )
    val modes = settings.modeInjections
    PromptSection(
        title = stringResource(R.string.prompt_page_mode_injection_tab),
        emptyLabel = stringResource(R.string.assistant_extensions_page_empty_mode_injections),
        empty = modes.isEmpty(),
    ) {
        modes.forEachIndexed { index, mode ->
            key(mode.id) {
                ExtensionListItem(
                    title = mode.name.ifBlank { stringResource(R.string.extension_content_unnamed) },
                    description = if (mode.enabled) "" else stringResource(R.string.chat_prompt_extensions_disabled),
                    shapes = cardGroupShapes(index, modes.size),
                    checked = mode.enabled && mode.id in assistant.modeInjectionIds,
                    enabled = editable && mode.enabled,
                    onCheckedChange = { checked ->
                        onUpdate { current ->
                            val ids = current.modeInjectionIds
                            current.copy(modeInjectionIds = if (checked) ids + mode.id else ids - mode.id)
                        }
                    },
                )
            }
        }
    }
    val lorebooks = settings.lorebooks
    PromptSection(
        title = stringResource(R.string.prompt_page_lorebook_tab),
        emptyLabel = stringResource(R.string.assistant_extensions_page_empty_lorebooks),
        empty = lorebooks.isEmpty(),
    ) {
        lorebooks.forEachIndexed { index, book ->
            key(book.id) {
                ExtensionListItem(
                    title = book.name.ifBlank { stringResource(R.string.extension_content_unnamed_lorebook) },
                    description = if (book.enabled) book.description else stringResource(R.string.chat_prompt_extensions_disabled),
                    shapes = cardGroupShapes(index, lorebooks.size),
                    checked = book.enabled && book.id in assistant.lorebookIds,
                    enabled = editable && book.enabled,
                    onCheckedChange = { checked ->
                        onUpdate { current ->
                            val ids = current.lorebookIds
                            current.copy(lorebookIds = if (checked) ids + book.id else ids - book.id)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PromptSection(title: String, emptyLabel: String, empty: Boolean, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (empty) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(cardGroupGap())) { content() }
        }
    }
}

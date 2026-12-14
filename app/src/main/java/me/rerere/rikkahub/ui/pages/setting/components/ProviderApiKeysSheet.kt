package me.rerere.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.sheet.SheetDetent
import com.moriafly.salt.ui.sheet.SheetDisplayMode
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.Switch
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.SaltModalSheet

@Composable
internal fun ProviderApiKeysSheet(
    visible: Boolean,
    provider: ProviderSetting.ApiKey,
    onDismiss: () -> Unit,
    onEdit: (ProviderSetting) -> Unit,
) {
    // Salt 会保留退场内容；每次打开重新读取草稿，不把明文写入 rememberSaveable。
    val rows = remember(provider.id, visible) { provider.keyDrafts().toMutableStateList() }
    val duplicates = rows.filter { it.value.isNotEmpty() }.groupingBy { it.value }
        .eachCount().filterValues { it > 1 }.keys
    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        displayMode = SheetDisplayMode.Bottom,
        detents = listOf(SheetDetent.Large),
        title = stringResource(R.string.setting_provider_page_api_keys_title),
        actions = {
            TextButton(
                enabled = visible && duplicates.isEmpty(),
                onClick = {
                    onEdit(provider.withKeyDrafts(rows))
                    onDismiss()
                },
            ) { Text(stringResource(R.string.confirm)) }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.setting_provider_page_api_key_multi_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                ProviderKeyCard(
                    number = index + 1,
                    row = row,
                    duplicate = row.value in duplicates,
                    onValueChange = { rows.editKey(index, it) },
                    onLabelChange = { rows[index] = rows[index].copy(label = it) },
                    onEnabledChange = { rows[index] = rows[index].copy(enabled = it) },
                    onDelete = {
                        rows.removeAt(index)
                        if (rows.isEmpty()) rows.add(ProviderKeyDraft())
                    },
                )
            }
            item {
                TextButton(onClick = { rows.add(ProviderKeyDraft()) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.setting_provider_page_api_key_add))
                }
            }
        }
    }
}

@Composable
private fun ProviderKeyCard(
    number: Int,
    row: ProviderKeyDraft,
    duplicate: Boolean,
    onValueChange: (String) -> Unit,
    onLabelChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    var revealed by remember(row.id) { mutableStateOf(false) }
    val title = stringResource(R.string.setting_provider_page_api_key_number, number)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(
                    checked = row.enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics { contentDescription = title },
                )
                IconButton(onClick = onDelete) {
                    Icon(HugeIcons.Delete01, stringResource(R.string.delete))
                }
            }
            OutlinedTextField(
                value = row.value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.setting_provider_page_api_key)) },
                singleLine = true,
                isError = duplicate,
                supportingText = if (duplicate) {
                    { Text(stringResource(R.string.setting_provider_page_api_keys_duplicate)) }
                } else null,
                visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { revealed = !revealed }) {
                        Icon(
                            if (revealed) HugeIcons.ViewOff else HugeIcons.View,
                            stringResource(if (revealed) R.string.setting_tts_page_hide_api_key else R.string.setting_tts_page_show_api_key),
                        )
                    }
                },
            )
            OutlinedTextField(
                value = row.label,
                onValueChange = onLabelChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.setting_provider_page_api_key_label)) },
                singleLine = true,
            )
        }
    }
}

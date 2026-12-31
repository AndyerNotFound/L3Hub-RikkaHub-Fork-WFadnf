package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.R

@Composable
internal fun RenameConversationForm(
    title: String,
    onTitleChange: (String) -> Unit,
    onRegenerate: (() -> Unit)?,
) {
    OutlinedTextField(
        value = title,
        onValueChange = onTitleChange,
        label = { Text(stringResource(R.string.chat_page_edit_title)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        singleLine = true,
        trailingIcon = onRegenerate?.let { regenerate ->
            {
                IconButton(onClick = regenerate) {
                    Icon(HugeIcons.Refresh01, stringResource(R.string.chat_page_regenerate_title))
                }
            }
        },
    )
}

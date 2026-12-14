package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import me.rerere.rikkahub.LauncherIcon
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.CardGroup

@Composable
internal fun LauncherIconPicker() {
    val context = LocalContext.current
    var current by remember(context) { mutableStateOf(LauncherIcon.current(context)) }
    CardGroup(title = { Text(stringResource(R.string.launcher_icon)) }) {
        LauncherIcon.entries.forEach { option ->
            item(
                modifier = Modifier.semantics {
                    role = Role.RadioButton
                    selected = current == option
                },
                onClick = {
                    if (current != option) {
                        option.select(context)
                        current = option
                    }
                },
                leadingContent = {
                    val preview = remember(context, option) {
                        requireNotNull(context.getDrawable(option.icon)).toBitmap(144, 144).asImageBitmap()
                    }
                    Image(preview, contentDescription = null, modifier = Modifier.size(40.dp))
                },
                headlineContent = { Text(stringResource(option.label)) },
                trailingContent = { RadioButton(selected = current == option, onClick = null) },
            )
        }
    }
}

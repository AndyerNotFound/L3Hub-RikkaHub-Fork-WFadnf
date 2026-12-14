package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Camera01
import me.rerere.hugeicons.stroke.Files02
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.context.LocalSettings

/** The same fixed actions live in exactly one of the two attachment menus. */
@Composable
internal fun AttachmentActionsRow(
    actions: ChatAttachmentPickerActions,
    assistant: Assistant,
    model: Model?,
    launch: (() -> Unit) -> Unit,
) {
    val search = searchModeOf(assistant.enableWebSearch, model)
    val audio = model?.findProvider(LocalSettings.current.providers) is ProviderSetting.Google
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val tile = Modifier.weight(1f)
        AttachmentTile(tile, search.icon(), stringResource(R.string.search_ability_search), search != SearchMode.OFF) {
            launch(actions.onSearch)
        }
        AttachmentTile(tile, HugeIcons.Camera01, stringResource(R.string.chat_camera)) { launch(actions.onTakePicture) }
        AttachmentTile(tile, HugeIcons.Image02, stringResource(R.string.chat_album)) { launch(actions.onPickAlbum) }
        AttachmentTile(tile, HugeIcons.Files02, stringResource(R.string.chat_files)) { launch(actions.onPickFile) }
        if (audio) {
            AttachmentTile(tile, HugeIcons.MusicNote03, stringResource(R.string.audio)) { launch(actions.onPickAudio) }
        }
    }
}

@Composable
private fun AttachmentTile(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (active) colors.primaryContainer else colors.secondaryContainer,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Text(
                text = label,
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 12.sp),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

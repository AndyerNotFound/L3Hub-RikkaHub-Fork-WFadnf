package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Modality
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Camera01
import me.rerere.hugeicons.stroke.Files02
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse

/** The same fixed actions live in exactly one of the two attachment menus. */
@Composable
internal fun AttachmentActionList(
    actions: ChatAttachmentPickerActions,
    assistant: Assistant,
    model: Model?,
    launch: (() -> Unit) -> Unit,
) {
    val search = searchModeOf(assistant.enableWebSearch, model)
    val audio = model?.inputModalities?.contains(Modality.AUDIO) == true
    val count = if (audio) 5 else 4
    Column {
        MotionExpandCollapse(visible = actions.inputState.messageContent.isNotEmpty()) {
            Box(Modifier.padding(bottom = ListItemDefaults.SegmentedGap)) {
                MediaFileInputRow(actions.inputState)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            ActionMenuItem(0, count, stringResource(R.string.search_ability_search), search.icon()) {
                launch(actions.onSearch)
            }
            ActionMenuItem(1, count, stringResource(R.string.chat_camera), HugeIcons.Camera01) {
                launch(actions.onTakePicture)
            }
            ActionMenuItem(2, count, stringResource(R.string.chat_album), HugeIcons.Image02) {
                launch(actions.onPickAlbum)
            }
            ActionMenuItem(3, count, stringResource(R.string.chat_files), HugeIcons.Files02) {
                launch(actions.onPickFile)
            }
            if (audio) {
                ActionMenuItem(4, count, stringResource(R.string.audio), HugeIcons.MusicNote03) {
                    launch(actions.onPickAudio)
                }
            }
        }
    }
}

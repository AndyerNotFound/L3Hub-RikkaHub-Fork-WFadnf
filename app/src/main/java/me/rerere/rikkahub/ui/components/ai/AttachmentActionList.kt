package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import me.rerere.rikkahub.ui.components.ui.ActionMenuItemShapes
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse

/** The same fixed actions live in exactly one of the two attachment menus. */
@Composable
internal fun AttachmentActionList(
    actions: ChatAttachmentPickerActions,
    assistant: Assistant,
    model: Model?,
    inMenu: Boolean = false,
    launch: (() -> Unit) -> Unit,
) {
    val search = searchModeOf(assistant.enableWebSearch, model)
    val audio = model?.inputModalities?.contains(Modality.AUDIO) == true
    // 文件选择面板仍用分段列表；只有悬浮菜单的点击区连续铺满。
    val arrangement = if (inMenu) Arrangement.Top else Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    @Composable
    fun itemShapes(index: Int) = if (inMenu) ActionMenuItemShapes else {
        ListItemDefaults.segmentedShapes(index, count = if (audio) 5 else 4)
    }

    Column {
        MotionExpandCollapse(visible = actions.inputState.messageContent.isNotEmpty()) {
            val preview = if (inMenu) Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)
            else Modifier.padding(bottom = ListItemDefaults.SegmentedGap)
            Box(preview) {
                MediaFileInputRow(actions.inputState)
            }
        }
        Column(verticalArrangement = arrangement) {
            ActionMenuItem(stringResource(R.string.search_ability_search), search.icon(), shapes = itemShapes(0)) {
                launch(actions.onSearch)
            }
            ActionMenuItem(stringResource(R.string.chat_camera), HugeIcons.Camera01, shapes = itemShapes(1)) {
                launch(actions.onTakePicture)
            }
            ActionMenuItem(stringResource(R.string.chat_album), HugeIcons.Image02, shapes = itemShapes(2)) {
                launch(actions.onPickAlbum)
            }
            ActionMenuItem(stringResource(R.string.chat_files), HugeIcons.Files02, shapes = itemShapes(3)) {
                launch(actions.onPickFile)
            }
            if (audio) {
                ActionMenuItem(stringResource(R.string.audio), HugeIcons.MusicNote03, shapes = itemShapes(4)) {
                    launch(actions.onPickAudio)
                }
            }
        }
    }
}

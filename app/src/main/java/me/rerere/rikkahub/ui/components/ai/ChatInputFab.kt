package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Voice
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.editingOrange
import me.rerere.rikkahub.ui.pages.chat.noticeBlue
import me.rerere.rikkahub.ui.theme.extendColors

internal val FabSize = 64.dp

@Composable
internal fun fabColor(appearance: FabAppearance): Color {
    val colors = MaterialTheme.colorScheme
    return when {
        appearance.microphone -> colors.primary
        appearance.status == ChatStatus.Failed -> MaterialTheme.extendColors.red6
        appearance.status == ChatStatus.Awaiting -> noticeBlue()
        appearance.status == ChatStatus.Editing -> editingOrange()
        else -> colors.primaryContainer
    }
}

@Composable
internal fun ChatInputFab(
    appearance: FabAppearance,
    color: Color,
    progress: () -> Float,
    audioInput: Boolean,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    interactive: Boolean,
    wheel: List<FloatingBarItem>,
    wheelRadius: Dp,
    onWheelAction: (FloatingBarItem) -> Unit,
    onHolding: (Boolean) -> Unit,
    holding: Boolean,
) {
    val mic = appearance.microphone
    val icon = when {
        mic || (holding && onHold != null) -> HugeIcons.Voice
        appearance.status == ChatStatus.Failed -> HugeIcons.Alert02
        appearance.status == ChatStatus.Awaiting -> HugeIcons.Notification01
        else -> HugeIcons.PencilEdit01
    }
    val description = stringResource(when {
        mic -> R.string.stop
        appearance.ring -> R.string.conversation_list_generating
        appearance.status == ChatStatus.Failed -> R.string.floating_chat_status_failed
        appearance.status == ChatStatus.Awaiting -> R.string.approval_notices
        appearance.status == ChatStatus.Editing -> R.string.editing
        else -> R.string.chat_input_placeholder
    })
    val voiceLabel = stringResource(if (audioInput) R.string.chat_record_audio else R.string.asr_button_content_description)
    val hit = if (interactive) Modifier.testTag("chat_input_fab")
        .clip(RoundedCornerShape(16.dp))
        .semantics { stateDescription = description }
        .then(
            if (!mic && (wheel.isNotEmpty() || onHold != null)) {
                fabWheelGesture(wheel, wheelRadius, voiceLabel, onClick, onHold, onWheelAction, onHolding)
            } else Modifier.combinedClickable(
                role = Role.Button, onClick = onClick, onLongClick = onHold,
                onLongClickLabel = if (mic) description else voiceLabel,
            ),
        ) else Modifier
    val transform = LocalNewChatTransform.current
    Box(Modifier.size(FabSize).onGloballyPositioned { transform?.anchor(it, color) }.graphicsLayer { alpha = (1f - progress() * 3f).coerceIn(0f, 1f) }.then(hit),
        contentAlignment = Alignment.Center,
    ) {
        if (appearance.ring && LocalFabUsage.current == null) {
            CircularProgressIndicator(Modifier.size(FabSize), color = MaterialTheme.extendColors.green6, strokeWidth = 4.dp)
        }
        Icon(
            icon, if (interactive) stringResource(if (mic) R.string.stop else R.string.chat_input_placeholder) else null,
            Modifier.size(28.dp), tint = if (color.luminance() > 0.18f) Color.Black else Color.White,
        )
    }
}

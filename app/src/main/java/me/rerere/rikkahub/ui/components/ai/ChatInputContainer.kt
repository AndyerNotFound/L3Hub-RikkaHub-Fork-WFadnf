package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Voice
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.wheelItems
import me.rerere.rikkahub.ui.components.fab.AppFabSpec
import me.rerere.rikkahub.ui.components.fab.AppFabWheelItem
import me.rerere.rikkahub.ui.components.fab.FabAnchor
import me.rerere.rikkahub.ui.components.fab.FabComposer
import me.rerere.rikkahub.ui.components.fab.PublishFab
import me.rerere.rikkahub.ui.components.fab.SpectrumColors
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.editingOrange
import me.rerere.rikkahub.ui.pages.chat.noticeBlue
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.extendColors

internal val LocalNoticeCount = androidx.compose.runtime.compositionLocalOf { 0 }

@Composable
private fun fabColor(appearance: FabAppearance): Color {
    val colors = MaterialTheme.colorScheme
    return when {
        appearance.microphone -> colors.primary
        appearance.status == ChatStatus.Failed -> MaterialTheme.extendColors.red6
        appearance.status == ChatStatus.Awaiting -> noticeBlue()
        appearance.status == ChatStatus.Editing -> editingOrange()
        appearance.status == ChatStatus.Archived -> colors.surfaceContainerHighest
        else -> colors.primaryContainer
    }
}

// The page measures the slot and owns the draft. Only the route host renders the button/editor.
@Composable
internal fun ChatInputContainer(
    fullscreenProgress: Float,
    appearance: FabAppearance,
    expanded: Boolean,
    color: Color,
    haze: HazeState,
    settings: DisplaySetting,
    audioInput: Boolean,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    onWheelAction: (FloatingBarItem) -> Unit,
    editor: @Composable (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val anchor = remember(density) { FabAnchor(density) }
    val usage = LocalFabUsage.current
    val wheel = remember(settings.fabWheelItems) { settings.fabWheelItems.wheelItems() }
    val mic = appearance.microphone
    val icon = when {
        mic -> HugeIcons.Voice
        appearance.status == ChatStatus.Failed -> HugeIcons.Alert02
        appearance.status == ChatStatus.Awaiting -> HugeIcons.Notification01
        appearance.status == ChatStatus.Archived -> HugeIcons.Package01
        else -> HugeIcons.BubbleChat
    }
    val description = stringResource(when {
        mic -> R.string.stop
        appearance.ring -> R.string.conversation_list_generating
        appearance.status == ChatStatus.Failed -> R.string.floating_chat_status_failed
        appearance.status == ChatStatus.Awaiting -> R.string.approval_notices
        appearance.status == ChatStatus.Editing -> R.string.editing
        appearance.status == ChatStatus.Archived -> R.string.chat_archived_read_only
        else -> R.string.chat_input_placeholder
    })
    val voiceLabel = stringResource(if (audioInput) R.string.chat_record_audio else R.string.asr_button_content_description)
    val dark = LocalDarkMode.current
    val archived = appearance.status == ChatStatus.Archived
    val items = if (mic || archived) emptyList() else wheel.mapIndexed { index, item ->
        // 月之暗面：首项是入射光，后面依次为红、橙、黄、绿、青、蓝、紫。
        val accent = if (index == 0) {
            if (dark) Color.White else Color.Black
        } else SpectrumColors[(index - 1) % SpectrumColors.size]
        AppFabWheelItem(item.icon, item.label(), accent) { onWheelAction(item) }
    }
    val transform = LocalNewChatTransform.current
    val surfaceBounds = remember { ComposerSurfaceBounds() }
    val locals = currentCompositionLocalContext
    val editorColor = if (settings.effectiveBackgroundEffect == BackgroundEffectType.OFF) {
        color
    } else Color.Transparent
    PublishFab(
        spec = AppFabSpec(icon, description, onClick, containerColor = fabColor(appearance), wheel = items),
        anchor = anchor,
        composer = FabComposer(
            expanded = expanded,
            fullscreen = fullscreenProgress,
            editorColor = editorColor,
            opaqueColor = color,
            ring = appearance.ring,
            microphone = mic,
            heldIcon = HugeIcons.Voice,
            noticeCount = LocalNoticeCount.current,
            voiceLabel = voiceLabel,
            onHold = onHold,
            capture = rememberHeldCapture(),
            onAnchor = { coords, tint -> transform?.anchor(coords, tint) },
            onBounds = { surfaceBounds.rect = it },
            decoration = { shape -> Modifier.chatInputHaze(haze, settings, color, shape) },
            water = { t -> Modifier.fabWater(usage.takeIf { t < 0.25f }, t) },
            editor = { ready ->
                androidx.compose.runtime.CompositionLocalProvider(locals) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalComposerSurfaceBounds provides surfaceBounds) {
                        editor(ready)
                    }
                }
            },
        ),
    )
    Box(Modifier.fillMaxWidth().then(anchor.slot()), contentAlignment = Alignment.Center) {
        // 切换视图 / 进出阅读态时读数淡入淡出，不再瞬间硬切掉
        val meterSpec = rememberEffectsSpec<Float>()
        AnimatedVisibility(
            visible = usage != null && anchor.expansion < 1f,
            enter = fadeIn(meterSpec),
            exit = fadeOut(meterSpec),
        ) {
            if (usage != null) {
                Box(Modifier.fillMaxWidth().height(64.dp)) {
                    ContextUsageMeter(usage, interactive = !expanded && anchor.expansion == 0f)
                }
            }
        }
    }
}

package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.Voice
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.wheelItems
import me.rerere.rikkahub.ui.components.dock.DockActionSpec
import me.rerere.rikkahub.ui.components.dock.DockAction
import me.rerere.rikkahub.ui.components.dock.DockAnchor
import me.rerere.rikkahub.ui.components.dock.DockComposer
import me.rerere.rikkahub.ui.components.dock.FloatingBarContent
import me.rerere.rikkahub.ui.components.dock.FloatingBarSpec
import me.rerere.rikkahub.ui.components.dock.PublishFloatingBar
import me.rerere.rikkahub.ui.components.dock.SpectrumColors
import me.rerere.rikkahub.ui.components.dock.StartFabVoice
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.editingOrange
import me.rerere.rikkahub.ui.pages.chat.noticeBlue
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.extendColors
import me.rerere.rikkahub.ui.theme.motionFloatAsState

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
    overlay: ComposerOverlayState,
    imeLift: WindowInsets,
    fullscreenProgress: Float,
    appearance: FabAppearance,
    expanded: Boolean,
    color: Color,
    haze: HazeState,
    settings: DisplaySetting,
    audioInput: Boolean,
    onClick: () -> Unit,
    startVoice: StartFabVoice?,
    onWheelAction: (FloatingBarItem) -> Unit,
    editor: @Composable (ready: Boolean, compactHit: Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val anchor = remember(density, imeLift) { DockAnchor(density, imeLift) }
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
    // 录音图标变化不能清空手势的轮盘列表，否则 pointerInput 会在手指松开前重启。
    val items = if (archived) emptyList() else wheel.mapIndexed { index, item ->
        // 月之暗面：首项是入射光，后面依次为红、橙、黄、绿、青、蓝、紫。
        val accent = if (index == 0) {
            if (dark) Color.White else Color.Black
        } else SpectrumColors[(index - 1) % SpectrumColors.size]
        DockAction(item.icon, item.label(), accent) { onWheelAction(item) }
    }
    val locals = currentCompositionLocalContext
    val editorColor = if (settings.effectiveBackgroundEffect == BackgroundEffectType.OFF) {
        color
    } else Color.Transparent
    PublishFloatingBar(
        FloatingBarSpec(
            action = DockActionSpec(icon, description, onClick, containerColor = fabColor(appearance), wheel = items),
            content = FloatingBarContent.ChatEditor(
                anchor = anchor,
                composer = DockComposer(
                    expanded = expanded,
                    compact = !expanded,
                    fullscreen = fullscreenProgress,
                    cornerRadius = ComposerCornerRadius,
                    editorColor = editorColor,
                    opaqueColor = color,
                    ring = appearance.ring,
                    microphone = mic,
                    noticeCount = LocalNoticeCount.current,
                    voiceLabel = voiceLabel,
                    startVoice = startVoice,
                    decoration = { shape -> Modifier.chatInputHaze(haze, settings, color, shape) },
                    water = { t -> Modifier.fabWater(usage, expansion = t, expanded = expanded) },
                    editor = { ready, compactHit ->
                        androidx.compose.runtime.CompositionLocalProvider(locals) {
                            androidx.compose.runtime.CompositionLocalProvider(LocalComposerOverlay provides overlay) {
                                editor(ready, compactHit)
                            }
                        }
                    },
                    overlay = {
                        overlay.panel?.let { panel ->
                            androidx.compose.runtime.CompositionLocalProvider(locals) {
                                androidx.compose.runtime.key(panel) { ComposerMenuLayer(panel, haze) }
                            }
                        }
                    },
                ),
            ),
        ),
    )
    // 高度包含读数与 Dock 之间的间距。轮盘长按只淡出读数，不改变占位。
    val meter = motionFloatAsState(if (!expanded && usage.hasReadings()) 1f else 0f, 160, "usageSpace")
    Spacer(
        Modifier.height(with(density) { anchor.usageHeightPx.toDp() } * meter.value)
            .onSizeChanged { anchor.usageInsetPx = it.height },
    )
    Spacer(Modifier.fillMaxWidth().then(anchor.slot()))
}

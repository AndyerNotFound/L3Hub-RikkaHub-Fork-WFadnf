package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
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
import me.rerere.rikkahub.ui.components.fab.AppFabSpec
import me.rerere.rikkahub.ui.components.fab.AppFabWheelItem
import me.rerere.rikkahub.ui.components.fab.FabAnchor
import me.rerere.rikkahub.ui.components.fab.FabComposer
import me.rerere.rikkahub.ui.components.fab.FabDockOffset
import me.rerere.rikkahub.ui.components.fab.FabStripHeight
import me.rerere.rikkahub.ui.components.fab.PublishFab
import me.rerere.rikkahub.ui.components.fab.SpectrumColors
import me.rerere.rikkahub.ui.components.fab.StartFabVoice
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.editingOrange
import me.rerere.rikkahub.ui.pages.chat.noticeBlue
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.extendColors
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec

// 读数先于编辑器文字退场；反向拖动时沿同一条曲线返回。
private const val UsageFadeEnd = 0.4f

internal fun usageAlpha(expansion: Float): Float {
    val t = (expansion / UsageFadeEnd).coerceIn(0f, 1f)
    return 1f - t * t * (3f - 2f * t)
}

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
    // 录音图标变化不能清空手势的轮盘列表，否则 pointerInput 会在手指松开前重启。
    val items = if (archived) emptyList() else wheel.mapIndexed { index, item ->
        // 月之暗面：首项是入射光，后面依次为红、橙、黄、绿、青、蓝、紫。
        val accent = if (index == 0) {
            if (dark) Color.White else Color.Black
        } else SpectrumColors[(index - 1) % SpectrumColors.size]
        AppFabWheelItem(item.icon, item.label(), accent) { onWheelAction(item) }
    }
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
            noticeCount = LocalNoticeCount.current,
            voiceLabel = voiceLabel,
            startVoice = startVoice,
            onBounds = { surfaceBounds.rect = it },
            decoration = { shape -> Modifier.chatInputHaze(haze, settings, color, shape) },
            water = { t -> Modifier.fabWater(usage.takeIf { t < 0.25f }, t) },
            editor = { ready ->
                androidx.compose.runtime.CompositionLocalProvider(locals) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalComposerOverlay provides overlay) {
                        editor(ready)
                    }
                }
            },
            overlay = {
                overlay.panel?.let { panel ->
                    androidx.compose.runtime.CompositionLocalProvider(locals) {
                        androidx.compose.runtime.key(panel) { ComposerMenuLayer(panel, surfaceBounds) }
                    }
                }
            },
        ),
    )
    Box(Modifier.fillMaxWidth().then(anchor.slot()), contentAlignment = Alignment.Center) {
        // 退场内容只读，退出完成后随 AnimatedVisibility 释放，避免留下不可见的点击区。
        val meterSpec = rememberEffectsSpec<Float>()
        AnimatedVisibility(
            visible = usage != null,
            enter = fadeIn(meterSpec),
            exit = fadeOut(meterSpec),
        ) {
            val last = remember { arrayOfNulls<FabUsage>(1) }
            if (usage != null) SideEffect { last[0] = usage }
            val shown = usage ?: last[0] ?: return@AnimatedVisibility
            val interactive = usage != null && !expanded && anchor.expansion == 0f
            if (anchor.expansion < UsageFadeEnd) {
                Box(
                    Modifier.fillMaxWidth().height(64.dp)
                        .graphicsLayer {
                            alpha = usageAlpha(anchor.expansion)
                            // 输入区底边有 8dp 留白，中心对齐全局 FAB，保留原有总占位。
                            translationY = ((FabStripHeight + 8.dp) / 2f - FabDockOffset).toPx()
                        }
                        .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {}),
                ) {
                    ContextUsageMeter(shown, interactive = interactive)
                }
            }
        }
    }
}

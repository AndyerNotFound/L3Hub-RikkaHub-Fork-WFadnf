package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.motionColorAsState
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec

@Composable
internal fun ChatInputModelIcon(model: Model?) {
    val modifier = Modifier.size(32.dp)
    if (model == null) {
        Icon(HugeIcons.Brain02, stringResource(R.string.setting_model_page_chat_model), modifier)
    } else {
        AutoAIIcon(
            name = model.modelId,
            modifier = modifier,
            color = Color.Transparent,
            iconPadding = 0.dp,
        )
    }
}

internal fun modelPillVerticalPadding(buttonHeight: Dp): Dp = ((buttonHeight - 32.dp) / 2f).coerceAtLeast(0.dp)

@Composable
internal fun ChatInputModelPill(model: Model?, reasoning: ReasoningLevel?, expanded: Boolean) {
    val name = model?.displayName ?: stringResource(R.string.model_list_select_model)
    val rollSlideSpec = rememberOffsetSpec()
    val rollFadeSpec = rememberEffectsSpec<Float>()
    val buttonHeight = LocalJoinedActionHeight.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = modelPillVerticalPadding(buttonHeight)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatInputModelIcon(model)
        if (reasoning != null) {
            val tint = motionColorAsState(reasoning.indicatorColor(), label = "reasoningTint")
            AnimatedContent(
                targetState = reasoning,
                modifier = Modifier.width(24.dp),
                contentAlignment = Alignment.CenterEnd,
                transitionSpec = { modelRoll(rollSlideSpec, rollFadeSpec) },
                label = "composerReasoning",
            ) { level ->
                Icon(level.icon(), level.badgeText(), Modifier.size(16.dp), tint = tint.value)
            }
        }
        AnimatedContent(
            targetState = name.takeIf { expanded },
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
            transitionSpec = { modelRoll(rollSlideSpec, rollFadeSpec) },
            label = "composerModelName",
        ) { title ->
            if (title != null) {
                Text(
                    title, Modifier.padding(start = 4.dp), maxLines = 1,
                    style = MaterialTheme.typography.labelMedium, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun modelRoll(
    slideSpec: FiniteAnimationSpec<IntOffset>,
    fadeSpec: FiniteAnimationSpec<Float>,
): ContentTransform =
    (slideInVertically(slideSpec) { it } + fadeIn(fadeSpec)) togetherWith
        (slideOutVertically(slideSpec) { -it } + fadeOut(fadeSpec))

/**
 * 输入框占位文案的切换：旧文案向下滑走、新文案自下方滑入，fade+scale 一起收。
 *
 * 逐字渐变那套在文案长度变化时宽度会跳、动画被打断还容易停在半透明的中间态，
 * 换成与消息折叠同一套 slide+fade+scale，进出同参同档；
 * 动画结束后退回普通 [Text]，不给静止状态留额外布局节点。
 */
@Composable
internal fun MorphingPlaceholder(
    target: String,
    modifier: Modifier = Modifier,
) {
    val slideSpec = rememberSlideSpec<IntOffset>()
    val scaleSpec = rememberSlideSpec<Float>()
    val fadeSpec = rememberEffectsSpec<Float>()
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = {
            (slideInVertically(slideSpec) { it / 2 } +
                fadeIn(fadeSpec) +
                scaleIn(scaleSpec, initialScale = 0.96f)) togetherWith
                (slideOutVertically(slideSpec) { it / 2 } +
                    fadeOut(fadeSpec) +
                    scaleOut(scaleSpec, targetScale = 0.96f))
        },
        label = "inputPlaceholder",
    ) { text ->
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

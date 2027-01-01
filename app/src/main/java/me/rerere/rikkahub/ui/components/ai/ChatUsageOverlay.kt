package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Transition
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.contextUsagePercent
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSizeSpec

/** 顶栏只占一个操作位。缺少实测值或 MAX 时仍能看历史账单，不伪造 0%。 */
@Composable
internal fun ChatUsageButton(
    usage: FabUsage?,
    visible: Boolean,
    dashboard: Transition<ChatQuotaView>,
    onToggle: () -> Unit,
    onShowStats: () -> Unit,
) {
    val expanded = dashboard.targetState == ChatQuotaView.Expanded
    val label = stringResource(if (expanded) R.string.chat_quota_bar_collapse else R.string.chat_quota_bar_expand)
    val title = stringResource(R.string.usage_conversation)
    val effects = rememberEffectsSpec<Color>()
    val background by dashboard.animateColor(transitionSpec = { effects }, label = "UsageButtonBackground") {
        if (it == ChatQuotaView.Expanded) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    }
    // 点击只挂在外层。切换图标和读数时不会叠出两个按钮，退场第一帧就交还手势。
    val action = if (!visible) Modifier.clearAndSetSemantics {} else Modifier
        .clip(RoundedCornerShape(16.dp))
        .background(background)
        .combinedClickable(
            role = Role.Button,
            onClickLabel = "$title · $label",
            onClick = onToggle,
            onLongClickLabel = stringResource(R.string.stats_page_title),
            onLongClick = onShowStats,
        )
    val fade = rememberContentTransition()
    val size = rememberSizeSpec()
    // TopAppBar 先测 actions 再分配标题宽度。用实际宽度做同一段过渡，末端固定，标题逐帧让位。
    AnimatedContent(
        targetState = visible to usage,
        contentKey = { (shown, data) -> shown to (data?.fraction != null) },
        modifier = action,
        contentAlignment = Alignment.CenterEnd,
        transitionSpec = { fade.using(SizeTransform(clip = true) { _, _ -> size }) },
        label = "ChatUsageAction",
    ) { (shown, data) ->
        if (!shown) {
            Spacer(Modifier.height(48.dp))
            return@AnimatedContent
        }
        Row(
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            val level = data?.fraction
            if (data != null && level != null && data.input != null) {
                val color = data.accent()
                val progress = motionFloatAsState(level, label = "ChatUsageLevel")
                CircularProgressIndicator(
                    progress = { progress.value.coerceIn(0f, 1f) },
                    modifier = Modifier.size(18.dp).clearAndSetSemantics {},
                    color = color,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                    strokeWidth = 2.5.dp,
                )
                AnimatedContent(
                    targetState = contextUsagePercent(data.input, data.limit),
                    contentAlignment = Alignment.CenterEnd,
                    transitionSpec = { fade.using(SizeTransform(clip = true) { _, _ -> size }) },
                    label = "ChatUsagePercent",
                ) { percent ->
                    Text(
                        text = "$percent%",
                        color = color,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            } else {
                Icon(HugeIcons.ChartColumn, contentDescription = title, modifier = Modifier.size(22.dp))
            }
        }
    }
}

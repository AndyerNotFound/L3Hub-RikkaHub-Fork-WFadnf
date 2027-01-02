package me.rerere.rikkahub.ui.components.dock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec

/** 与轮盘复用同一份快捷操作；只有下行读取 Pager 的逐帧偏移。 */
data class HomeDockSpec(
    val topActions: List<DockAction>,
    val tabs: List<DockSideAction>,
    val position: () -> Float,
) {
    init {
        require(topActions.size <= 3)
        require(tabs.size == 3)
    }
}

/** 普通页面的一行固定操作栏；双操作时末项为主操作，三操作时中间为主操作。 */
data class PageDockSpec(
    val actions: List<DockAction>,
    val avoidIme: Boolean = false,
) {
    init {
        require(actions.size in 1..3)
    }

    val primaryIndex: Int get() = actions.size / 2
}

private val RowHeight = DockDimensions.ButtonSize
private val Gap = DockDimensions.Margin
internal val HomeDockShift = (RowHeight + Gap) / 2
// 窗口安全区由页面负责；末项与悬浮栏之间再留 8dp，收起上行时不改变列表滚动范围。
internal val PageDockClearance = DockDimensions.CompactInset + DockDimensions.Height + 8.dp
internal val HomeDockTabsClearance = PageDockClearance
internal val HomeDockClearance = HomeDockTabsClearance + RowHeight + Gap

@Composable
internal fun HomeDock(
    dock: HomeDockSpec,
    hasBackdrop: Boolean,
    collapsed: Boolean,
    active: Boolean,
    progress: Float,
    contentProgress: Float = 1f,
    primaryHit: Modifier,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(DockDimensions.Margin)
            .graphicsLayer { alpha = ((progress - 0.2f) / 0.8f).coerceIn(0f, 1f) * contentProgress }
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        val actions = dock.topActions
        AnimatedVisibility(
            visible = !collapsed && actions.isNotEmpty(),
            enter = expandVertically(rememberFixedSpec(220), expandFrom = Alignment.Bottom) + fadeIn(rememberFixedSpec(170)),
            exit = shrinkVertically(rememberFixedSpec(180), shrinkTowards = Alignment.Bottom) + fadeOut(rememberFixedSpec(140)),
        ) {
            DockActionRow(
                actions = actions,
                hasBackdrop = hasBackdrop,
                active = active,
                collapsed = collapsed,
                primaryHit = primaryHit,
                primaryTag = "home_primary",
                modifier = Modifier.fillMaxWidth().padding(bottom = Gap).height(RowHeight),
            )
        }
        HomeTabs(dock, active, hasBackdrop)
    }
}

@Composable
internal fun PageDock(
    dock: PageDockSpec,
    hasBackdrop: Boolean,
    active: Boolean,
    progress: Float,
    contentProgress: Float = 1f,
    primaryHit: Modifier,
    modifier: Modifier = Modifier,
) {
    DockActionRow(
        actions = dock.actions,
        hasBackdrop = hasBackdrop,
        primaryIndex = dock.primaryIndex,
        active = active,
        collapsed = false,
        primaryHit = primaryHit,
        primaryTag = "page_primary",
        modifier = modifier.fillMaxWidth().padding(DockDimensions.Margin).height(RowHeight)
            .graphicsLayer { alpha = ((progress - 0.2f) / 0.8f).coerceIn(0f, 1f) * contentProgress }
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
    )
}

@Composable
private fun DockActionRow(
    actions: List<DockAction>,
    hasBackdrop: Boolean,
    active: Boolean,
    collapsed: Boolean,
    primaryHit: Modifier,
    primaryTag: String,
    primaryIndex: Int? = null,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Gap)) {
        var lastCount by remember { mutableStateOf(actions.size) }
        if (actions.isNotEmpty()) SideEffect { lastCount = actions.size }
        // 按位置复用按钮，退出时只保留画面，不再响应旧操作。
        repeat(3) { index ->
            val action = actions.getOrNull(index)
            var last by remember { mutableStateOf(action) }
            if (action != null) SideEffect { last = action }
            val fraction by animateFloatAsState(
                targetValue = if (action != null || (actions.isEmpty() && index < lastCount)) 1f else 0f,
                animationSpec = rememberEffectsSpec(), label = "homeActionPresence",
            )
            val item = action ?: last
            if (item != null && fraction > 0f) {
                DockAction(
                    action = item,
                    hasBackdrop = hasBackdrop,
                    primary = if (primaryIndex != null) index == primaryIndex else
                        (actions.size == 3 && index == 1) || (actions.size == 1 && index == 0),
                    enabled = active && !collapsed && action != null && !item.loading,
                    primaryHit = primaryHit,
                    primaryTag = primaryTag,
                    modifier = Modifier.weight(fraction).graphicsLayer { alpha = fraction },
                )
            }
        }
    }
}

@Composable
private fun DockAction(
    action: DockAction,
    hasBackdrop: Boolean,
    primary: Boolean,
    enabled: Boolean,
    primaryHit: Modifier,
    primaryTag: String,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        action.containerColor != Color.Unspecified -> action.containerColor
        primary -> colors.primary
        hasBackdrop -> Color.Transparent
        else -> colors.surfaceContainerHigh
    }
    val content = when {
        action.containerColor != Color.Unspecified -> contentColorFor(action.containerColor)
        primary -> colors.onPrimary
        else -> action.color
    }
    Box(
        modifier.fillMaxHeight().clip(RoundedCornerShape(DockDimensions.ButtonRadius))
            .background(container)
            .then(
                if (primary) primaryHit.testTag(primaryTag)
                else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = action.onClick)
            )
            .semantics { contentDescription = action.label },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.padding(horizontal = Gap),
            horizontalArrangement = Arrangement.spacedBy(Gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (action.loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(DockDimensions.IconSize),
                    color = content,
                    strokeWidth = 2.dp,
                )
            } else {
                val fade = rememberContentTransition()
                AnimatedContent(
                    targetState = action.icon to action.color,
                    transitionSpec = { fade }, label = "homeActionIcon",
                ) { (icon, _) ->
                    Icon(icon, null, Modifier.size(DockDimensions.IconSize), tint = content)
                }
            }
            val slide = rememberSlideSpec<IntOffset>()
            val effects = rememberEffectsSpec<Float>()
            AnimatedContent(
                targetState = action.label to action.color,
                modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                contentKey = { it.first },
                transitionSpec = {
                    (slideInVertically(slide) { it } + fadeIn(effects)) togetherWith
                        (slideOutVertically(slide) { -it } + fadeOut(effects))
                },
                label = "homeActionLabel",
            ) { (label, _) ->
                Text(label, color = content, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HomeTabs(dock: HomeDockSpec, active: Boolean, hasBackdrop: Boolean) {
    val colors = MaterialTheme.colorScheme
    val tabs = dock.tabs
    val position = dock.position().coerceIn(0f, tabs.lastIndex.toFloat())
    val track = if (hasBackdrop) Color.Transparent else colors.surfaceContainerHigh
    val highlight = if (hasBackdrop) {
        colors.primary.copy(alpha = 0.26f)
    } else {
        lerp(colors.surfaceContainerHigh, colors.primary, 0.26f)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(RowHeight).clip(CircleShape).background(track)) {
        val step = maxWidth / tabs.size
        Box(
            Modifier.offset(x = step * position).width(step).fillMaxHeight().clip(CircleShape)
                .background(highlight),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            tabs.forEachIndexed { i, tab ->
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).testTag("home_tab_$i")
                        .selectable(position.roundToInt() == i, enabled = active, role = Role.Tab, onClick = tab.onClick)
                        .padding(horizontal = Gap),
                    horizontalArrangement = Arrangement.spacedBy(Gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(tab.icon, null, Modifier.size(DockDimensions.IconSize), tint = colors.primary)
                    Text(tab.label, color = colors.primary, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

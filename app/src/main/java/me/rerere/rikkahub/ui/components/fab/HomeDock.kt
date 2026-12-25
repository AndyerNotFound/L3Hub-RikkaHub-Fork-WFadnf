package me.rerere.rikkahub.ui.components.fab

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

/** 与轮盘复用同一份快捷操作；只有下行读取 Pager 的逐帧偏移。 */
data class HomeDockSpec(
    val search: AppFabWheelItem,
    val providers: AppFabWheelItem,
    val tabs: List<AppFabSide>,
    val position: () -> Float,
) {
    init { require(tabs.size == 3) }
}

private val RowHeight = 48.dp
private val Gap = 4.dp
internal val HomeDockInset = 8.dp
internal val HomeDockShift = (RowHeight + Gap) / 2
// 列表一直按两行避让，滚动收起时不改变末项的滚动范围。
internal val HomeDockClearance = RowHeight * 2 + Gap + HomeDockInset * 4

@Composable
internal fun HomeDock(
    dock: HomeDockSpec,
    spec: AppFabSpec,
    collapsed: Boolean,
    active: Boolean,
    progress: Float,
    primaryHit: Modifier,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(HomeDockInset)
            .graphicsLayer { alpha = ((progress - 0.2f) / 0.8f).coerceIn(0f, 1f) }
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        AnimatedVisibility(
            visible = !collapsed,
            enter = expandVertically(rememberFixedSpec(220), expandFrom = Alignment.Bottom) + fadeIn(rememberFixedSpec(170)),
            exit = shrinkVertically(rememberFixedSpec(180), shrinkTowards = Alignment.Bottom) + fadeOut(rememberFixedSpec(140)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = Gap).height(RowHeight),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Shortcut(dock.search, true, active && !collapsed)
                val transition = rememberContentTransition()
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                        .background(colors.primary).testTag("home_primary")
                        .semantics { contentDescription = spec.label }
                        .then(primaryHit),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalContentColor provides colors.onPrimary) {
                        FabIcon(spec, 22.dp)
                        AnimatedContent(
                            targetState = spec.label,
                            modifier = Modifier.padding(horizontal = 6.dp).clearAndSetSemantics {},
                            transitionSpec = { transition }, label = "homePrimaryLabel",
                        ) { label ->
                            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Shortcut(dock.providers, false, active && !collapsed)
            }
        }
        HomeTabs(dock, active)
    }
}

@Composable
private fun Shortcut(action: AppFabWheelItem, first: Boolean, enabled: Boolean) {
    val outer = RowHeight / 2
    val shape = if (first) RoundedCornerShape(outer, 4.dp, 4.dp, outer)
        else RoundedCornerShape(4.dp, outer, outer, 4.dp)
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(RowHeight).clip(shape).background(colors.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = action.onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(action.icon, action.label, Modifier.size(22.dp), tint = colors.onSurface) }
}

@Composable
private fun HomeTabs(dock: HomeDockSpec, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    val tabs = dock.tabs
    val position = dock.position().coerceIn(0f, tabs.lastIndex.toFloat())
    val index = position.toInt().coerceAtMost(tabs.lastIndex - 1)
    val accent = lerp(tabs[index].color, tabs[index + 1].color, position - index)
    BoxWithConstraints(Modifier.fillMaxWidth().height(RowHeight).clip(CircleShape).background(colors.surfaceContainerHigh)) {
        val step = maxWidth / tabs.size
        Box(
            Modifier.offset(x = step * position).width(step).fillMaxHeight().clip(CircleShape)
                .background(lerp(colors.surfaceContainerHigh, accent, 0.26f)),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            tabs.forEachIndexed { i, tab ->
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).testTag("home_tab_$i")
                        .selectable(position.roundToInt() == i, enabled = active, role = Role.Tab, onClick = tab.onClick)
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(tab.icon, null, Modifier.size(20.dp), tint = colors.onSurface)
                    Text(tab.label, color = colors.onSurface, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

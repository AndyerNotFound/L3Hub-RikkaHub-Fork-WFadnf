package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

/** 助手设置分类栏规格：与设置页侧边栏同款，收起 56dp 图标栏，展开 236dp 带标签。 */
internal val ASSISTANT_RAIL_COLLAPSED_WIDTH = 56.dp
internal val ASSISTANT_RAIL_EXPANDED_WIDTH = 236.dp
internal val AssistantRailMotionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private const val RAIL_ITEM_HEIGHT_DP = 44
private const val RAIL_ITEM_SPACING_DP = 2
private const val RAIL_LIST_TOP_PADDING_DP = 4
private val RAIL_LIST_BOTTOM_PADDING = 12.dp

/**
 * 助手设置分类栏（设置页侧边栏同款结构）：宽度由外部动画驱动，收起时只留图标，
 * 展开时图标按钮移出标签列，行规格在收放之间保持一致，胶囊不会跳位。
 */
@Composable
internal fun AssistantSettingsRail(
    width: State<Dp>,
    expanded: Boolean,
    selectedTab: AssistantSettingsTab,
    onSelectTab: (AssistantSettingsTab) -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .layout { measurable, constraints ->
                val targetWidth = width.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                val childConstraints = constraints.copy(minWidth = targetWidth, maxWidth = targetWidth)
                val placeable = measurable.measure(childConstraints)
                layout(targetWidth, placeable.height) { placeable.place(0, 0) }
            },
        color = colors.surfaceContainer,
        shadowElevation = if (expanded) 6.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            // 收起时只留右侧 44dp 菜单按钮贴右缘，展开后按钮随宽度平移，不换组件。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.weight(1f))
                RailIconButton(
                    icon = HugeIcons.Menu03,
                    label = stringResource(
                        if (expanded) R.string.settings_sidebar_collapse else R.string.settings_sidebar_expand,
                    ),
                    onClick = onToggle,
                )
            }

            AssistantRailList(
                expanded = expanded,
                selectedTab = selectedTab,
                onSelectTab = onSelectTab,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AssistantRailList(
    expanded: Boolean,
    selectedTab: AssistantSettingsTab,
    onSelectTab: (AssistantSettingsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = AssistantSettingsTab.entries
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val selectedIndex = tabs.indexOf(selectedTab)
    val gliderOffsetDp = if (selectedIndex >= 0) {
        RAIL_LIST_TOP_PADDING_DP + selectedIndex * (RAIL_ITEM_HEIGHT_DP + RAIL_ITEM_SPACING_DP)
    } else {
        null
    }
    val targetYPx = with(density) {
        (gliderOffsetDp ?: RAIL_LIST_TOP_PADDING_DP).dp.toPx()
    }
    val animatedYPx by animateFloatAsState(
        targetValue = targetYPx,
        animationSpec = rememberFixedSpec<Float>(200, AssistantRailMotionEasing),
        label = "assistantRailGlider",
    )
    val gliderAlpha by animateFloatAsState(
        targetValue = if (gliderOffsetDp != null) 1f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "assistantRailGliderAlpha",
    )
    val labelAlpha by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "assistantRailLabels",
    )

    Box(modifier = modifier.fillMaxWidth().clipToBounds()) {
        // 常驻单个胶囊，位移与透明度都在绘制阶段读取，滚动时与列表像素对齐。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .height(RAIL_ITEM_HEIGHT_DP.dp)
                .graphicsLayer {
                    translationY = animatedYPx - scrollState.value
                    alpha = gliderAlpha
                }
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(
                    top = RAIL_LIST_TOP_PADDING_DP.dp,
                    bottom = RAIL_LIST_BOTTOM_PADDING,
                ),
            verticalArrangement = Arrangement.spacedBy(RAIL_ITEM_SPACING_DP.dp),
        ) {
            tabs.forEach { tab ->
                val selected = selectedTab == tab
                val label = tab.label()
                Row(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .fillMaxWidth()
                        .height(RAIL_ITEM_HEIGHT_DP.dp)
                        .clip(CircleShape)
                        .clickable { onSelectTab(tab) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = if (expanded) null else label,
                        tint = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .graphicsLayer { alpha = labelAlpha }
                            .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
                    )
                }
            }
        }
    }
}

@Composable
private fun RailIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

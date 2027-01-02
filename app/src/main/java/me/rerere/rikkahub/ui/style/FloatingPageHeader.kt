package me.rerere.rikkahub.ui.style

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.separationBorder

/** 宿主只装饰导航按钮。返回（包括编辑中的取消）、标题和操作仍由各页持有。 */
internal typealias FloatingNavigation = @Composable (back: @Composable () -> Unit) -> Unit

internal val LocalFloatingNavigation = compositionLocalOf<FloatingNavigation?> { null }

@Composable
internal fun FloatingPageHeader(
    navigation: FloatingNavigation,
    navigationIcon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier,
    windowInsets: WindowInsets,
    scrollBehavior: TopAppBarScrollBehavior?,
    subtitle: (@Composable () -> Unit)? = null,
) {
    // 原页面的 nestedScroll 仍在。没有大标题去测量折叠距离时，不能让它吞掉列表的上滑。
    SideEffect {
        scrollBehavior?.state?.apply {
            heightOffsetLimit = 0f
            heightOffset = 0f
        }
    }
    val background = CustomColors.pageContainerColor
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to background,
                    0.42f to background.copy(alpha = 0.94f),
                    1f to background.copy(alpha = 0f),
                ),
            )
            .windowInsetsPadding(windowInsets)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        content = {
            Box { navigation(navigationIcon) }
            HeaderPill {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions,
                )
            }
            HeaderPill {
                Column(
                    modifier = Modifier
                        .semantics { heading() }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ProvideTextStyle(MaterialTheme.typography.titleMedium, title)
                    if (subtitle != null) ProvideTextStyle(MaterialTheme.typography.labelSmall, subtitle)
                }
            }
        },
    ) { children, constraints ->
        // 两侧优先按实际内容测量，空 actions 不占宽。能居中就居中，窄屏多操作时标题独占下一行。
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leading = children[0].measure(loose)
        val start = leading.width + gap
        val trailing = children[1].measure(loose.copy(maxWidth = (width - start).coerceAtLeast(0)))
        val end = if (trailing.width == 0) width else width - trailing.width - gap
        val available = end - start
        val label = children[2].measure(
            loose.copy(maxWidth = if (available < 112.dp.roundToPx()) width else available),
        )
        val stacked = label.width > available
        val rowHeight = maxOf(leading.height, trailing.height, if (stacked) 0 else label.height)
        val height = if (stacked) rowHeight + gap + label.height else rowHeight
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            leading.placeRelative(0, (rowHeight - leading.height) / 2)
            trailing.placeRelative(width - trailing.width, (rowHeight - trailing.height) / 2)
            val center = (width - label.width) / 2
            if (stacked) {
                label.placeRelative(center, rowHeight + gap)
            } else {
                label.placeRelative(center.coerceIn(start, end - label.width), (rowHeight - label.height) / 2)
            }
        }
    }
}

@Composable
private fun HeaderPill(content: @Composable () -> Unit) {
    val color = MaterialTheme.colorScheme.surfaceContainer
    Surface(
        shape = CircleShape,
        color = color,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = separationBorder(color),
        shadowElevation = 3.dp,
        content = content,
    )
}

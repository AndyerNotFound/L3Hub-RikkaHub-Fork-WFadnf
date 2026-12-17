package me.rerere.rikkahub.ui.components.fab

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.FabPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * 所有普通页面共用的脚手架：内容底部统一让出全局 FAB 条的整条高度。
 *
 * 只增加内容区的底部内边距，不改 Scaffold 自身尺寸；页面容器色、背景图仍然铺到屏幕最底，
 * 所以 FAB 条下面不会多出一条不同颜色的底带。
 */
@Composable
internal fun FabScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable (PaddingValues) -> Unit,
) {
    val insets = remember(contentWindowInsets) { contentWindowInsets.withAppFabStrip() }
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        containerColor = containerColor,
        contentColor = contentColor,
        contentWindowInsets = insets,
        content = content,
    )
}

/** 在原有 insets 的底边再叠上 FAB 条高度；不依赖导航栏高度是多少。 */
internal fun WindowInsets.withAppFabStrip(): WindowInsets = AddedBottomInsets(this, FabStripHeight)

private class AddedBottomInsets(private val base: WindowInsets, private val extra: Dp) : WindowInsets {
    override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int =
        base.getLeft(density, layoutDirection)
    override fun getTop(density: Density): Int = base.getTop(density)
    override fun getRight(density: Density, layoutDirection: LayoutDirection): Int =
        base.getRight(density, layoutDirection)
    override fun getBottom(density: Density): Int = base.getBottom(density) + with(density) { extra.roundToPx() }
}

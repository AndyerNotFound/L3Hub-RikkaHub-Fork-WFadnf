package me.rerere.rikkahub.ui.components.dock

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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 列表直接使用这个值作为 contentPadding。固定标题、分页容器和 IME 只使用 [viewport]，
 * 把 FAB 的避让距离放到里面的滚动末尾，不要缩短整页。Scaffold 在测量时更新 padding，
 * 所以委托给原值，不能在组合时把四条边拍成快照。
 */
internal class FabPadding(
    val viewport: PaddingValues,
    val clearance: Dp,
) : PaddingValues by viewport {
    override fun calculateBottomPadding(): Dp = viewport.calculateBottomPadding() + clearance
}

@Composable
internal fun DockScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    // 只有声明了 Dock 的页面才需要为它留出滚动尾距。
    fabClearance: Dp = 0.dp,
    content: @Composable (FabPadding) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        containerColor = containerColor,
        contentColor = contentColor,
        contentWindowInsets = contentWindowInsets,
    ) { viewport ->
        content(remember(viewport, fabClearance) { FabPadding(viewport, fabClearance) })
    }
}

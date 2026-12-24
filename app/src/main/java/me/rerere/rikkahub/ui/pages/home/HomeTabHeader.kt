package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 首页三页共用的紧凑标题行；系统栏留白由调用方的 modifier 或外层状态提供。 */
@Composable
internal fun HomeTabHeader(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/** 滚动内容钻入固定顶栏时，用与页面一致的底色向上淡出，不留硬边。 */
@Composable
internal fun HomeHeaderScrim(color: Color, height: Dp) {
    Spacer(
        Modifier.fillMaxWidth().height(height).drawBehind {
            drawRect(Brush.verticalGradient(0.75f to color, 1f to color.copy(alpha = 0f)))
        },
    )
}

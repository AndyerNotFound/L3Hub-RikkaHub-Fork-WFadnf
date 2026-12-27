package me.rerere.rikkahub.ui.components.dock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

/** 从左到右四个固定位置。双翼占用中间两个，左右都不跨过主键。 */
internal fun fabSideIndex(slot: Int, count: Int): Int? {
    require(count == 2 || count == 4)
    return (slot - (4 - count) / 2).takeIf { it in 0 until count }
}

// 不把点击闭包、滑动进度或正在插值的颜色当成内容身份。
internal data class FabSideFace(val icon: ImageVector, val label: String)

@Composable
internal fun FabSideIcon(face: FabSideFace, size: Dp, tint: Color) {
    val slide = rememberFixedSpec<IntOffset>(180)
    val fade = rememberFixedSpec<Float>(180)
    AnimatedContent(
        targetState = face,
        contentAlignment = Alignment.Center,
        transitionSpec = {
            val enter = slideInVertically(slide) { it } + fadeIn(fade)
            val exit = slideOutVertically(slide) { -it } + fadeOut(fade)
            (enter togetherWith exit).using(null)
        },
        label = "fabSideIconRoll",
    ) { drawing ->
        // 描述和点击始终属于外面的唯一按钮，旧图标只负责退场。
        Icon(
            drawing.icon,
            contentDescription = null,
            modifier = Modifier.size(size).testTag("app_fab_side_icon"),
            tint = tint,
        )
    }
}

/** 仅在双翼和四翼交接时插值；平时指示点直接跟随 Pager，不再追一层动画。 */
@Composable
internal fun FabSideHighlight(count: Int, highlight: Float, fourFraction: Float, size: Dp) {
    var lastPair by remember { mutableFloatStateOf(0f) }
    var lastFour by remember { mutableFloatStateOf(0f) }
    val pair = if (count == 2) highlight else lastPair
    val four = if (count == 4) highlight else lastFour
    SideEffect {
        if (count == 2) lastPair = highlight else lastFour = highlight
    }
    val x = lerp(
        fabHighlightDp(pair, 2) - fabRowWidthDp(2) / 2f,
        fabHighlightDp(four, 4) - fabRowWidthDp(4) / 2f,
        fourFraction,
    )
    val color = lerpColor(fabHighlightColor(pair, 2), fabHighlightColor(four, 4), fourFraction)
    Box(Modifier.offset(x = x.dp).size(size).background(color, CircleShape).testTag("app_fab_highlight"))
}

// Extracted from ChatList.kt
package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp

// 顶部渐隐：消息滚到标题栏下面时逐渐透明，从状态栏一直淡出到标题栏下沿之外，保证标题可读。
// 让内容自己变透明而不是盖一层背景色，背景图和动态渐变背景才不会被盖住。
//
// 这条渐隐靠离屏图层做 DstIn 遮罩：整块列表先录进一张离线纹理，再按渐变扣掉 alpha。
// 流式生成期间同样保留渐隐，避免开始或停止生成时顶部遮罩突变。
internal fun Modifier.topFadingEdge(height: Dp): Modifier {
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val fadeHeight = height.toPx()
            val brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.6f to Color.Black.copy(alpha = 0.15f),
                1f to Color.Black,
                startY = 0f,
                endY = fadeHeight,
            )
            onDrawWithContent {
                drawContent()
                drawRect(brush, size = Size(size.width, fadeHeight), blendMode = BlendMode.DstIn)
            }
        }
}

/**
 * 消息列表上下两条内容渐隐共用同一个离屏图层：顶部让标题栏下面的内容淡出，
 * 底部让滚到输入区/FAB 后面的消息淡出。两者都用 DstIn 改内容 alpha，
 * 不叠主题色，所以背景图和动态背景不会被染出一条色带。
 */
internal fun Modifier.messageFadingEdges(
    top: Dp,
    bottom: () -> Float,
    bottomOffset: () -> Float = { 0f },
): Modifier {
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val topHeight = top.toPx()
            val topBrush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.6f to Color.Black.copy(alpha = 0.15f),
                1f to Color.Black,
                startY = 0f,
                endY = topHeight.coerceAtLeast(1f),
            )
            onDrawWithContent {
                drawContent()
                if (topHeight > 0f) {
                    drawRect(topBrush, size = Size(size.width, topHeight), blendMode = BlendMode.DstIn)
                }
                // 键盘弹起时底部渐隐落在输入栏到键盘上沿之间，不跟着键盘藏到屏幕外。
                val bottomEdge = (size.height - bottomOffset().coerceAtLeast(0f)).coerceAtLeast(0f)
                val bottomHeight = bottom().coerceIn(0f, bottomEdge)
                if (bottomHeight > 0f) {
                    val bottomBrush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.6f to Color.Black.copy(alpha = 0.15f),
                        1f to Color.Black,
                        startY = 0f,
                        endY = bottomHeight,
                    )
                    translate(top = bottomEdge - bottomHeight) {
                        drawRect(
                            bottomBrush,
                            size = Size(size.width, bottomHeight),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                }
            }
        }
}

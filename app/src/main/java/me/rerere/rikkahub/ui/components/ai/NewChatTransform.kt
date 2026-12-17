package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

internal val LocalNewChatTransform = staticCompositionLocalOf<NewChatTransform?> { null }

internal class NewChatTransform {
    private var button: LayoutCoordinates? = null
    private var pane: LayoutCoordinates? = null
    private var tint = Color.Transparent
    private var origin = Rect.Zero
    private val progress = Animatable(0f)

    fun anchor(coordinates: LayoutCoordinates, color: Color) {
        button = coordinates
        tint = color
    }

    suspend fun expand(spec: AnimationSpec<Float>) {
        val target = pane?.takeIf { it.isAttached } ?: return
        val source = button?.takeIf { it.isAttached } ?: return
        origin = target.localBoundingBoxOf(source)
        if (origin.isEmpty) return
        try {
            progress.animateTo(1f, spec)
        } finally {
            progress.snapTo(0f)
        }
    }

    @Composable
    fun container(): Modifier {
        val surface = MaterialTheme.colorScheme.surface
        return Modifier.onGloballyPositioned { pane = it }.drawWithContent {
            drawContent()
            val t = progress.value
            if (t <= 0f) return@drawWithContent
            // 先拉宽成胶囊，再沿纵向铺满聊天窗格。
            val x = 1f - (1f - t) * (1f - t)
            val y = t * t
            val radius = origin.height / 2f * (1f - t)
            drawRoundRect(
                color = lerp(tint, surface, x),
                topLeft = Offset(origin.left * (1f - x), origin.top * (1f - y)),
                size = Size(origin.width + (size.width - origin.width) * x,
                    origin.height + (size.height - origin.height) * y),
                cornerRadius = CornerRadius(radius),
            )
        }
    }
}

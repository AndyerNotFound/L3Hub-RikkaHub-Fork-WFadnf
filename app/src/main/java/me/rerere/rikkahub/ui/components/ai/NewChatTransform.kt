package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

internal val LocalNewChatTransform = staticCompositionLocalOf<NewChatTransform?> { null }

/**
 * 新建会话时旧页面记下源 FAB 的窗口矩形，新会话页拿它当起点自己展开。
 * [revealing] 为真时路由转场直接让位，不再插一段滑动/淡入把展开盖掉。
 */
internal class NewChatReveal {
    var source: Rect? = null
    var accent: Color = Color.Transparent
    /** 目标：新建会话时是新会话的 id，从轮盘打开页面时是那张 Screen。 */
    var target: Any? = null
    val revealing: Boolean get() = target != null

    /** 从 FAB 的矩形把目标页面展开出来；[source] 是 FAB 在窗口里的矩形。 */
    fun start(target: Any, source: Rect?, accent: Color = Color.Transparent) {
        this.source = source?.takeIf { !it.isEmpty }
        this.accent = accent
        this.target = target
    }

    /** 路由转场让位只针对这次展开的目标页；别的页面照常走自己的转场。 */
    fun reveals(destination: Any?): Boolean {
        val target = target ?: return false
        return target == destination ||
            (target is Uuid && destination is Screen.Chat && destination.id == target.toString())
    }
}

internal val LocalNewChatReveal = staticCompositionLocalOf { NewChatReveal() }

internal class NewChatTransform {
    private var button: LayoutCoordinates? = null
    private var tint = Color.Transparent

    fun anchor(coordinates: LayoutCoordinates, color: Color) {
        button = coordinates
        tint = color
    }

    /** 把源 FAB 的矩形交给 [target] 那张新会话页。 */
    fun handOff(reveal: NewChatReveal, target: Uuid) {
        reveal.start(target, button?.takeIf { it.isAttached }?.boundsInWindow(), tint)
    }
}

/**
 * 挂在新会话页最外层：从源 FAB 的矩形沿着圆角一路长到整页，把页面本身裁出来。
 * 展开完就是正常页面，不再有第二段切换。
 */
@Composable
internal fun rememberNewChatRevealModifier(key: Any): Modifier {
    val reveal = LocalNewChatReveal.current
    val id = key
    val progress = remember(id) { Animatable(if (reveal.target == id) 0f else 1f) }
    val spec = rememberFixedSpec<Float>(340)
    var paneOrigin by remember(id) { mutableStateOf(Offset.Zero) }
    var placed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        if (reveal.target != id) return@LaunchedEffect
        try {
            if (progress.value == 1f) progress.snapTo(0f)
            snapshotFlow { placed }.filter { it }.first()
            progress.animateTo(1f, spec)
        } finally {
            // 先清目标再收动画：即使协程已取消，下一次页面转场也不会继续误判为展开中。
            if (reveal.target == id) {
                reveal.target = null
                reveal.source = null
            }
            progress.snapTo(1f)
        }
    }
    return Modifier
        .onGloballyPositioned {
            paneOrigin = it.positionInWindow()
            placed = true
        }
        .drawWithContent {
            val t = progress.value
            if (t >= 1f) {
                drawContent()
                return@drawWithContent
            }
            val fallbackHalf = 28.dp.toPx()
            val fallbackCenterY = size.height - 38.dp.toPx()
            val source = reveal.source ?: Rect(
                size.width / 2f - fallbackHalf, fallbackCenterY - fallbackHalf,
                size.width / 2f + fallbackHalf, fallbackCenterY + fallbackHalf,
            )
            val left0 = source.left - paneOrigin.x
            val top0 = source.top - paneOrigin.y
            val right0 = source.right - paneOrigin.x
            val bottom0 = source.bottom - paneOrigin.y
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        Rect(
                            lerp(left0, 0f, t),
                            lerp(top0, 0f, t),
                            lerp(right0, size.width, t),
                            lerp(bottom0, size.height, t),
                        ),
                        CornerRadius(lerp((bottom0 - top0) / 2f, 0f, t)),
                    ),
                )
            }
            clipPath(path) {
                this@drawWithContent.drawContent()
            }
        }
}

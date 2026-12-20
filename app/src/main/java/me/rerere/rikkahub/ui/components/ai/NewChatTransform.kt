package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.util.lerp
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.fab.FabSource

// 统一用页面转场的线性时间，分段缓动。两组 FAB 只在完全透明的间隙换手。
private const val WHEEL_END = 0.56f
private const val FAB_START = 0.60f

private fun phase(time: Float, start: Float, end: Float): Float =
    FastOutSlowInEasing.transform(((time - start) / (end - start)).coerceIn(0f, 1f))

internal class PageReveal(val target: Any, val source: FabSource) {
    val progress = Animatable(0f)

    val departingWheel get() = source.wheel?.takeIf { progress.value < WHEEL_END }
    val remainingTravel get() = 1f - phase(progress.value, 0f, WHEEL_END)
    val fabAlpha get() = if (departingWheel != null) {
        1f - phase(progress.value, 0.12f, WHEEL_END)
    } else {
        phase(progress.value, FAB_START, 1f)
    }

    fun matches(destination: Any?): Boolean = target == destination ||
        (target is Uuid && destination is Screen.Chat && destination.id == target.toString())
}

/** 一次导航只交接一次。旧页面迟到的取消事件不能清掉下一次的来源。 */
internal class NewChatReveal(private val enabled: Boolean = true) {
    var current by mutableStateOf<PageReveal?>(null)
        private set

    val fabAlpha: Float get() = current?.fabAlpha ?: 1f

    fun start(target: Any, source: FabSource?) {
        current = if (enabled && source != null && !source.bounds.isEmpty) PageReveal(target, source) else null
    }

    fun reveals(destination: Any?): Boolean = current?.matches(destination) == true

    // 首帧前就返回时，目标页的 LaunchedEffect 根本不会启动，不能只依赖它的 finally。
    @Composable
    fun TrackDestination(destination: Any?) {
        val pending = current ?: return
        if (!pending.matches(destination)) SideEffect { finish(pending) }
    }

    fun finish(request: PageReveal) {
        if (current === request) current = null
    }
}

internal val LocalNewChatReveal = staticCompositionLocalOf { NewChatReveal() }

/** 仅路由外层裁剪一次。首帧沿用源控件的颜色与轮廓，页面内容随后显露。 */
@Composable
internal fun rememberNewChatRevealModifier(key: Any, spec: FiniteAnimationSpec<Float>): Modifier {
    val reveal = LocalNewChatReveal.current
    // 快速返回时先交还全局 FAB，本页在路由退场期间仍沿用正在展开的轮廓，不能跳成全屏。
    var bound by remember(reveal, key) { mutableStateOf<PageReveal?>(null) }
    val request = reveal.current?.takeIf { it.matches(key) } ?: bound ?: return Modifier
    val surface = MaterialTheme.colorScheme.surface
    var origin by remember(request) { mutableStateOf<Offset?>(null) }
    val path = remember(request) { Path() }
    LaunchedEffect(request) {
        bound = request
        try {
            snapshotFlow { origin }.filterNotNull().first()
            request.progress.animateTo(1f, spec)
        } finally {
            if (bound === request) bound = null
            reveal.finish(request)
        }
    }
    return Modifier
        .onGloballyPositioned { origin = it.positionInWindow() }
        .drawWithContent {
            val offset = origin ?: return@drawWithContent
            val time = request.progress.value
            if (time >= 1f) {
                drawContent()
                return@drawWithContent
            }
            val t = phase(time, 0f, 1f)
            val source = request.source
            val bounds = source.bounds
            val rect = Rect(
                lerp(bounds.left - offset.x, 0f, t),
                lerp(bounds.top - offset.y, 0f, t),
                lerp(bounds.right - offset.x, size.width, t),
                lerp(bounds.bottom - offset.y, size.height, t),
            )
            path.reset()
            path.addRoundRect(RoundRect(rect, CornerRadius(source.radiusPx * (1f - t))))
            clipPath(path) {
                this@drawWithContent.drawContent()
                // 先让高饱和的格子底色过渡到页面底色，再显露内容，避免整块亮色闪屏。
                val cover = 1f - phase(time, 0.10f, 0.64f)
                if (cover > 0f) drawRect(lerp(source.color, surface, phase(time, 0f, 0.32f)), alpha = cover)
            }
        }
}

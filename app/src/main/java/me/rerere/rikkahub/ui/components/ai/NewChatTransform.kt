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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.util.lerp
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.fab.FabSource
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

internal class PageReveal(val target: Any, val source: FabSource) {
    val progress = Animatable(0f)

    fun matches(destination: Any?): Boolean = target == destination ||
        (target is Uuid && destination is Screen.Chat && destination.id == target.toString())
}

/** 一次导航只交接一次。旧页面迟到的取消事件不能清掉下一次的来源。 */
internal class NewChatReveal(private val enabled: Boolean = true) {
    var current by mutableStateOf<PageReveal?>(null)
        private set

    val fabAlpha: Float get() {
        val active = current ?: return 1f
        return ((active.progress.value - 0.65f) / 0.35f).coerceIn(0f, 1f)
    }

    fun start(target: Any, source: FabSource?) {
        current = if (enabled && source != null && !source.bounds.isEmpty) PageReveal(target, source) else null
    }

    fun reveals(destination: Any?): Boolean = current?.matches(destination) == true

    fun finish(request: PageReveal) {
        if (current === request) current = null
    }
}

internal val LocalNewChatReveal = staticCompositionLocalOf { NewChatReveal() }

/** 仅路由外层裁剪一次。首帧沿用源控件的颜色与轮廓，页面内容随后显露。 */
@Composable
internal fun rememberNewChatRevealModifier(key: Any): Modifier {
    val reveal = LocalNewChatReveal.current
    val request = reveal.current?.takeIf { it.matches(key) } ?: return Modifier
    val spec = rememberFixedSpec<Float>(340)
    var origin by remember(request) { mutableStateOf<Offset?>(null) }
    val path = remember(request) { Path() }
    LaunchedEffect(request) {
        try {
            snapshotFlow { origin }.filterNotNull().first()
            request.progress.animateTo(1f, spec)
        } finally {
            reveal.finish(request)
        }
    }
    return Modifier
        .onGloballyPositioned { origin = it.positionInWindow() }
        .drawWithContent {
            val offset = origin ?: return@drawWithContent
            val t = request.progress.value
            if (t >= 1f) {
                drawContent()
                return@drawWithContent
            }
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
                if (t < 0.35f) drawRect(source.color, alpha = 1f - t / 0.35f)
            }
        }
}

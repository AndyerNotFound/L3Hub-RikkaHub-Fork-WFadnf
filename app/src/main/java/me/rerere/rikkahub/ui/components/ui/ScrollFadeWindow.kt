package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import me.rerere.rikkahub.ui.modifier.motionBlurOnToggle
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

/** 文本样式生成中，整组思考窗口的高度 */
val ScrollFadeWindowHeight: Dp = 256.dp

/** 卡片样式生成中，整组思考窗口的高度（沿用原版卡片 100dp 的预览窗口） */
val ScrollFadeCardWindowHeight: Dp = 100.dp

/** 上下渐变遮罩有多高 */
private val ScrollFadeMaskHeight: Dp = 40.dp

private const val FollowIdleMillis = 200L
private enum class WindowFollow { Locked, Paused, AtBottom }

/**
 * 一扇带渐变遮罩的可滚窗口。
 *
 * 两个量分开管：
 * - [open] 决定容器高度：收起时高度归零，展开时长到「这一态该有的高度」。
 * - [windowed] 决定「该有的高度」是窗口高度还是内容高度：封顶时内容裁进 [height] 高的窗口里
 *   自己滚动、上下各压一层渐变遮罩；放开后长到内容本身的高度，遮罩一起淡掉。
 *
 * 展开 / 收起与「封顶 / 放开」都是一次容器变换：高度和遮罩走同一段动画，
 * 不会出现「高度已经放开、遮罩还盖着」的半截状态。
 *
 * 遮罩按滚动位置各自显隐：滚到顶不画上沿、滚到底不画下沿，内容不够高时两侧都不画。
 * 内容还在长（流式输出）时窗口跟着贴底，看到的始终是刚写出来的那一段。
 */
@Composable
fun ScrollFadeWindow(
    open: Boolean,
    windowed: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = ScrollFadeWindowHeight,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val windowPx = with(density) { height.toPx() }
    val maskPx = with(density) { ScrollFadeMaskHeight.toPx() }
    // 窗口里的内容按无限高度排版，量到的就是全文高度
    var contentHeightPx by remember { mutableStateOf(0) }

    // 收起 / 展开：容器高度
    val openProgress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = rememberSpatialSpec(),
        label = "scrollFadeWindowOpen",
    )
    // 封顶 / 放开：窗口高度与全文高度之间，遮罩跟着这一个进度淡出
    val capProgress by animateFloatAsState(
        targetValue = if (windowed) 0f else 1f,
        animationSpec = rememberSpatialSpec(),
        label = "scrollFadeWindowCap",
    )

    val fullPx = contentHeightPx.toFloat()
    // 这一态该有的高度：封顶时是窗口高度，放开时是内容高度；再乘上收放进度。
    // 内容还没量到、这一态又是「放开成全文」时干脆先不封顶，让它按自然高度排一次，
    // 免得第一帧先按窗口高度画一遍再跳成全文
    val basePx = when {
        fullPx > 0f -> {
            val cappedPx = minOf(windowPx, fullPx)
            cappedPx + (fullPx - cappedPx) * capProgress.coerceIn(0f, 1f)
        }

        windowed -> windowPx
        else -> null
    }
    // Null 表示这一帧先按自然高度量一次：既不给高度上限，也不挂 verticalScroll。
    // 把 unbounded 高度交给 scroll 节点正是 Compose 在 LazyColumn 里报的异常。
    val capPx: Float? = basePx
        ?.times(openProgress.coerceIn(0f, 1f))
        ?.takeIf { it.isFinite() }
        ?: if (open) null else 0f

    val atTop by remember { derivedStateOf { scrollState.value <= 0 } }
    val atBottom by remember { derivedStateOf { scrollState.value >= scrollState.maxValue - 1 } }
    // 遮罩只在窗口封顶时画；离屏层也跟着只在需要画遮罩时开——
    // 流式输出期间每来一个 token 都要重录一整块内容，白白多一层离屏合成很贵
    val masksNeeded = windowed || capProgress < 0.999f
    val topEdge by animateFloatAsState(
        targetValue = if (atTop) 0f else 1f,
        animationSpec = rememberEffectsSpec(),
        label = "scrollFadeMaskTop",
    )
    val bottomEdge by animateFloatAsState(
        targetValue = if (atBottom) 0f else 1f,
        animationSpec = rememberEffectsSpec(),
        label = "scrollFadeMaskBottom",
    )

    val followModifier = if (open && windowed) {
        val mode = remember(scrollState) { mutableStateOf(WindowFollow.Locked) }
        val connection = remember(scrollState) {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    // 包括松手后的惯性滚动。内容增高和 scrollTo 不派发嵌套滚动。
                    if (consumed.y > 0f) {
                        mode.value = WindowFollow.Paused
                    } else if (consumed.y < 0f && !scrollState.canScrollForward) {
                        mode.value = WindowFollow.AtBottom
                    }
                    return Offset.Zero
                }
            }
        }
        LaunchedEffect(scrollState) {
            // 触底后只等滚动停止，新增内容不重置计时。
            snapshotFlow { mode.value == WindowFollow.AtBottom && !scrollState.isScrollInProgress }
                .collectLatest { idle ->
                    if (idle) {
                        delay(FollowIdleMillis)
                        if (mode.value == WindowFollow.AtBottom && !scrollState.isScrollInProgress) {
                            mode.value = WindowFollow.Locked
                        }
                    }
                }
        }
        LaunchedEffect(scrollState) {
            snapshotFlow {
                if (mode.value == WindowFollow.Locked && !scrollState.isScrollInProgress) scrollState.maxValue else null
            }.collect { end ->
                if (end != null && end != Int.MAX_VALUE && scrollState.value < end) scrollState.scrollTo(end)
            }
        }
        Modifier.nestedScroll(connection)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 容器变换时补一层模糊，和卡片收放的手感一致
            .motionBlurOnToggle(windowed)
            // DstIn 只作用于本层：先把内容录进一张离屏纹理，再按渐变扣掉 alpha。
            // 和列表顶部的渐隐同一个做法，背景图和动态渐变不会被盖住。
            // 遮罩已经退场的帧不必再开这一层——流式期间每来一个 token 都要重录一整块内容
            .graphicsLayer {
                compositingStrategy = if (masksNeeded) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }
            }
            .drawWithContent {
                drawContent()
                val viewport = size.height
                val mask = maskPx.coerceAtMost(viewport / 2f)
                if (mask <= 0f) return@drawWithContent
                // 遮罩按容器变换的进度退场：窗口长到全文时两层一起淡掉
                val fade = 1f - capProgress
                val topAlpha = topEdge * fade
                val bottomAlpha = bottomEdge * fade
                // DstIn 是 dst * src：靠「源头多透明」来扣掉内容的 alpha。
                // 淡出遮罩要的是源头越来越不透明（而不是整体降低源头 alpha，
                // 那样遮罩内侧那条边会跟着变半透明，露出一道硬边）
                if (topAlpha > 0.01f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 1f - topAlpha), Color.Black),
                            startY = 0f,
                            endY = mask,
                        ),
                        size = Size(size.width, mask),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (bottomAlpha > 0.01f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - bottomAlpha)),
                            startY = viewport - mask,
                            endY = viewport,
                        ),
                        topLeft = Offset(0f, viewport - mask),
                        size = Size(size.width, mask),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            // heightIn 必须在 verticalScroll 外侧：scroll 节点校验之前，
            // 约束就已经被收成有限高度。
            .then(
                if (capPx != null) {
                    Modifier.heightIn(max = with(density) { capPx.toDp() })
                } else {
                    Modifier
                }
            )
            .clipToBounds()
            .then(followModifier)
            // capPx 为 null 时这一帧只量自然高度，不能把无限高度交给 verticalScroll。
            .then(if (capPx != null) Modifier.verticalScroll(scrollState) else Modifier)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { contentHeightPx = it.height }
        ) {
            content()
        }
    }
}

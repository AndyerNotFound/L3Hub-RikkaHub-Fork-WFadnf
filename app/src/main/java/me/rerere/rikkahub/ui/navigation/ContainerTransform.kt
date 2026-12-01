package me.rerere.rikkahub.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import me.rerere.rikkahub.Screen

/**
 * 容器变换的起点：被点的那一行在窗口里的矩形，以及它的圆角。
 *
 * 用窗口坐标而不是某一列的本地坐标：横屏时被点的行在中列、要开的页在右列，
 * 两列各有自己的原点，只有窗口坐标是共同的度量。
 */
@Immutable
data class ContainerTransformOrigin(
    val bounds: Rect,
    val corner: Dp,
)

/**
 * 一次「从这一行长成这一页」的记账。
 *
 * <p>只记一条：同一时刻能点的行只有一行，能播的转场也只有一个。记成一对
 * （矩形, 目标页）而不是队列：点了行却没换成页（那一下被拦下来、或者打开了别的窗口），
 * 下一条记录直接把它覆盖掉，不会攒出一条越用越长的历史。
 *
 * <p>为什么不把矩形直接塞给导航器：行在 Compose 里、导航器在栈那一层，
 * 两者之间只有一条 [Screen] 的通道。所以行记矩形、导航器把矩形跟目标页绑在一起，
 * 转场那边按「这一页是不是刚被绑上的那一页」取用。
 */
@Stable
class ContainerTransformState {

    private var origin: ContainerTransformOrigin? = null
    private var target: Screen? = null

    /** 点了某一行：把这一行的矩形交给下一次导航 */
    fun record(origin: ContainerTransformOrigin) {
        this.origin = origin
        this.target = null
    }

    /** 导航器受理了某一页：从现在起，这一页的进出场都用刚记下的那条矩形 */
    fun bind(screen: Screen) {
        if (origin != null) target = screen
    }

    /** 这一页要不要走容器变换；不是刚点过的那一行要去的那一页，就返回 null */
    fun originOf(screen: Screen): ContainerTransformOrigin? {
        val recorded = origin ?: return null
        return if (screen == target) recorded else null
    }
}

/**
 * 窗口级的账本，由 [NavScaffold] 提供。
 *
 * 没有窗口包着的地方（预览、导出图）读到 null，行照样能点，只是退回普通转场。
 */
val LocalContainerTransform = compositionLocalOf<ContainerTransformState?> { null }

/**
 * 一行自己的起点记录器：量一次自己的窗口矩形，点下去时交给账本。
 *
 * 矩形在布局阶段就量好（[onGloballyPositioned]），点击那一刻只是读一个字段 ——
 * 放在点击里现量会隔一帧，滚动刚停时那一下会量到上一帧的位置。
 */
@Stable
class ContainerTransformRecorder internal constructor(
    private val state: ContainerTransformState?,
    private val corner: Dp,
) {
    internal var bounds: Rect? = null

    /** 点下去的那一刻记一次；还没量过（或者没有账本）就什么也不做 */
    fun record() {
        val measured = bounds ?: return
        state?.record(ContainerTransformOrigin(measured, corner))
    }

    // TEMP-DIAG：验完删掉
    internal fun debugText(): String =
        bounds?.let { "行 ${it.left.toInt()},${it.top.toInt()} ${it.width.toInt()}x${it.height.toInt()}" }
            ?: "行·还没量过"
}

/** 行里调它拿一个记录器；[corner] 是这个按钮自己的圆角，容器变换的起点形状按它来 */
@Composable
fun rememberContainerTransformRecorder(corner: Dp): ContainerTransformRecorder {
    val state = LocalContainerTransform.current
    return remember(state, corner) { ContainerTransformRecorder(state, corner) }
}

/** 把这一行的窗口矩形持续喂给 [recorder] */
fun Modifier.containerTransformSource(recorder: ContainerTransformRecorder): Modifier =
    onGloballyPositioned { coordinates -> recorder.bounds = coordinates.boundsInWindow() }

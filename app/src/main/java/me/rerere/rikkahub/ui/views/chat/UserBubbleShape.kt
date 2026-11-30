package me.rerere.rikkahub.ui.views.chat

import kotlin.math.min

/**
 * 用户消息气泡的四角解算：单条 / 多条·首 / 多条·中 / 多条·尾四种形态。
 *
 * 半径沿用 Compose 版的两档（圆角 22dp、尖角 7dp），按角位分配：
 *
 * ```
 * 形态        左上  右上  右下  左下
 * 单条        尖    圆    尖    圆
 * 多条·首     圆    尖    尖    尖
 * 多条·中     尖    尖    尖    尖
 * 多条·尾     尖    尖    尖    圆
 * ```
 *
 * 「尖」是拼接缝：同角色相邻的两条气泡在这里贴成一颗 button group 的接缝，
 * 单条消息则保留左上 / 右下两只尖角，作为「从右上进来、往右下出去」的方向标记。
 *
 * 按下时圆角收向 M3 small（8dp），尖角不动——形变只发生在圆角上，
 * 接缝的形状不跟着抖。
 *
 * 角位用 start / end 命名，左右镜像由调用方按布局方向决定；本类纯逻辑、
 * 不依赖 Android，JVM 单测直接覆盖（见 `UserBubbleShapeTest`）。
 */
object UserBubbleShape {

    /** 圆角半径（dp）。与 Compose 版用户气泡的大圆角一致。 */
    const val ROUND_RADIUS_DP: Float = 22f

    /** 尖角半径（dp）。不是 0：7dp 让接缝读起来是「收角」而不是被裁掉。 */
    const val SHARP_RADIUS_DP: Float = 7f

    /** 按下时的圆角半径（dp），取 M3 的 small 档。 */
    const val PRESSED_ROUND_RADIUS_DP: Float = 8f

    const val TOP_START: Int = 0
    const val TOP_END: Int = 1
    const val BOTTOM_END: Int = 2
    const val BOTTOM_START: Int = 3

    /**
     * 四种形态的尖角位。
     *
     * @param joinedToPrevious 与上一条同角色消息相邻（这条不是组首）
     * @param joinedToNext     与下一条同角色消息相邻（这条不是组尾）
     */
    @JvmStatic
    fun sharpCorners(joinedToPrevious: Boolean, joinedToNext: Boolean): BooleanArray {
        val sharp = BooleanArray(4)
        when {
            joinedToPrevious && joinedToNext -> {
                // 多条·中：四角全尖，上下都是接缝
                sharp[TOP_START] = true
                sharp[TOP_END] = true
                sharp[BOTTOM_END] = true
                sharp[BOTTOM_START] = true
            }

            joinedToNext -> {
                // 多条·首：右上、右下、左下是接缝，左上留圆角当组首的开口
                sharp[TOP_END] = true
                sharp[BOTTOM_END] = true
                sharp[BOTTOM_START] = true
            }

            joinedToPrevious -> {
                // 多条·尾：左上、右上、右下是接缝，左下留圆角收尾
                sharp[TOP_START] = true
                sharp[TOP_END] = true
                sharp[BOTTOM_END] = true
            }

            else -> {
                // 单条：左上 / 右下两只尖角，斜对着指出消息的进出方向
                sharp[TOP_START] = true
                sharp[BOTTOM_END] = true
            }
        }
        return sharp
    }

    /** 静止形态的四角半径（dp）。 */
    @JvmStatic
    fun restingRadiusDp(sharp: BooleanArray, roundDp: Float, sharpDp: Float): FloatArray =
        FloatArray(4) { if (sharp[it]) sharpDp else roundDp }

    /** 按下形态的四角半径（dp）：圆角收向 small 档，尖角原地不动。 */
    @JvmStatic
    fun pressedRadiusDp(sharp: BooleanArray, roundDp: Float, sharpDp: Float): FloatArray {
        val pressedRound = min(roundDp, PRESSED_ROUND_RADIUS_DP)
        return FloatArray(4) { if (sharp[it]) sharpDp else pressedRound }
    }

    /**
     * 两个形态之间按 [t] 插值。
     *
     * [t] 夹在 0..1：松开时的回弹曲线会过冲，过冲后的负半径会让
     * 形状画出反向圆角，宁可把回弹的尾巴截掉。
     */
    @JvmStatic
    fun lerpDp(from: FloatArray, to: FloatArray, t: Float): FloatArray {
        val clamped = t.coerceIn(0f, 1f)
        return FloatArray(4) { from[it] + (to[it] - from[it]) * clamped }
    }

    /** dp → px。 */
    @JvmStatic
    fun toPx(radiusDp: FloatArray, density: Float): FloatArray =
        FloatArray(4) { (radiusDp[it].coerceAtLeast(0f)) * density }
}

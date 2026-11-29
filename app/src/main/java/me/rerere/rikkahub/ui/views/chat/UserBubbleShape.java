package me.rerere.rikkahub.ui.views.chat;

/**
 * 用户消息气泡的四角解算：单条 / 多条·首 / 多条·中 / 多条·尾四种形态。
 *
 * <p>半径沿用 Compose 版的两档（圆角 22dp、尖角 7dp），按角位分配：
 *
 * <pre>
 * 形态        左上  右上  右下  左下
 * 单条        尖    圆    尖    圆
 * 多条·首     圆    尖    尖    尖
 * 多条·中     尖    尖    尖    尖
 * 多条·尾     尖    尖    尖    圆
 * </pre>
 *
 * <p>「尖」是拼接缝：同角色相邻的两条气泡在这里贴成一颗 button group 的接缝，
 * 单条消息则保留左上 / 右下两只尖角，作为「从右上进来、往右下出去」的方向标记。
 *
 * <p>按下时圆角收向 M3 small（8dp），尖角不动——形变只发生在圆角上，
 * 接缝的形状不跟着抖。
 *
 * <p>角位用 start / end 命名，左右镜像由调用方按布局方向决定；本类纯逻辑、
 * 不依赖 Android，JVM 单测直接覆盖（见 {@code UserBubbleShapeTest}）。
 */
public final class UserBubbleShape {

    /** 圆角半径（dp）。与 Compose 版用户气泡的大圆角一致。 */
    public static final float ROUND_RADIUS_DP = 22f;

    /** 尖角半径（dp）。不是 0：7dp 让接缝读起来是「收角」而不是被裁掉。 */
    public static final float SHARP_RADIUS_DP = 7f;

    /** 按下时的圆角半径（dp），取 M3 的 small 档。 */
    public static final float PRESSED_ROUND_RADIUS_DP = 8f;

    public static final int TOP_START = 0;
    public static final int TOP_END = 1;
    public static final int BOTTOM_END = 2;
    public static final int BOTTOM_START = 3;

    private UserBubbleShape() {
    }

    /**
     * 四种形态的尖角位。
     *
     * @param joinedToPrevious 与上一条同角色消息相邻（这条不是组首）
     * @param joinedToNext     与下一条同角色消息相邻（这条不是组尾）
     */
    public static boolean[] sharpCorners(boolean joinedToPrevious, boolean joinedToNext) {
        boolean[] sharp = new boolean[4];
        if (joinedToPrevious && joinedToNext) {
            // 多条·中：四角全尖，上下都是接缝
            sharp[TOP_START] = true;
            sharp[TOP_END] = true;
            sharp[BOTTOM_END] = true;
            sharp[BOTTOM_START] = true;
        } else if (joinedToNext) {
            // 多条·首：右上、右下、左下是接缝，左上留圆角当组首的开口
            sharp[TOP_END] = true;
            sharp[BOTTOM_END] = true;
            sharp[BOTTOM_START] = true;
        } else if (joinedToPrevious) {
            // 多条·尾：左上、右上、右下是接缝，左下留圆角收尾
            sharp[TOP_START] = true;
            sharp[TOP_END] = true;
            sharp[BOTTOM_END] = true;
        } else {
            // 单条：左上 / 右下两只尖角，斜对着指出消息的进出方向
            sharp[TOP_START] = true;
            sharp[BOTTOM_END] = true;
        }
        return sharp;
    }

    /** 静止形态的四角半径（dp）。 */
    public static float[] restingRadiusDp(boolean[] sharp, float roundDp, float sharpDp) {
        float[] radius = new float[4];
        for (int i = 0; i < 4; i++) {
            radius[i] = sharp[i] ? sharpDp : roundDp;
        }
        return radius;
    }

    /** 按下形态的四角半径（dp）：圆角收向 small 档，尖角原地不动。 */
    public static float[] pressedRadiusDp(boolean[] sharp, float roundDp, float sharpDp) {
        float pressedRound = Math.min(roundDp, PRESSED_ROUND_RADIUS_DP);
        float[] radius = new float[4];
        for (int i = 0; i < 4; i++) {
            radius[i] = sharp[i] ? sharpDp : pressedRound;
        }
        return radius;
    }

    /**
     * 两个形态之间按 {@code t} 插值。
     *
     * <p>{@code t} 夹在 0..1：松开时的回弹曲线会过冲，过冲后的负半径会让
     * 形状画出反向圆角，宁可把回弹的尾巴截掉。
     */
    public static float[] lerpDp(float[] from, float[] to, float t) {
        float clamped = Math.max(0f, Math.min(1f, t));
        float[] radius = new float[4];
        for (int i = 0; i < 4; i++) {
            radius[i] = from[i] + (to[i] - from[i]) * clamped;
        }
        return radius;
    }

    /** dp → px。 */
    public static float[] toPx(float[] radiusDp, float density) {
        float[] radius = new float[4];
        for (int i = 0; i < 4; i++) {
            radius[i] = Math.max(0f, radiusDp[i]) * density;
        }
        return radius;
    }
}

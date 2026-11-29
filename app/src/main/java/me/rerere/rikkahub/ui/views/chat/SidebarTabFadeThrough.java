package me.rerere.rikkahub.ui.views.chat;

/**
 * 侧栏切 Tab 用的 fade through 曲线。
 *
 * <p>fade through 与 crossfade 的差别就在中间那一下：crossfade 是两层同时半透明地叠着，
 * 看起来像「同一层在换颜色」；fade through 是旧的先退干净，再让新的进场 ——
 * 中间有一小段两层都不可见，观感是「换了一层」。所以这里把总进度切成两段：
 * 前 {@link #OUT_FRACTION} 归退场，其余归进场，两段严格不重叠。
 *
 * <p>数值照仓库里已经在用的 {@code com.google.android.material.transition.MaterialFadeThrough}：
 * <ul>
 *   <li>退场只淡出，不缩放（那个类的 {@code ScaleProvider.setScaleOnDisappear(false)}）</li>
 *   <li>进场从 {@link #IN_START_SCALE}（0.92）放大到原尺寸</li>
 *   <li>时长取 {@code motionDurationLong1}，本类不写死，由调用方按动画档位传进来</li>
 * </ul>
 *
 * <p>为什么不用 Compose 的 {@code FadeThroughNavigationTransitions}：那套的 0.8 / 1.05
 * 是给整屏目的地切换用的，套在一整列会话上会从 0.8 缩到中间再涨回来，边缘空出一大圈。
 * 侧栏的会话列表是屏幕的一块区域，用 View 库这一版 0.92、退场不缩，才贴这个尺寸。
 *
 * <p>抽成不碰 View 的纯计算类是为了能单独测：曲线对不对，看「中间有没有那一小段空」就够了，
 * 不用起一个真的 {@code RecyclerView}。
 */
public final class SidebarTabFadeThrough {

    /**
     * 退场占的比例。
     *
     * <p>M3 的 fade through 是 90ms 退场 + 210ms 进场，总 300ms；90 / 300 = 0.3。
     * 换成别的总时长时，两段的时长由 {@link #outDuration} / {@link #inDuration} 按同一比例拆。
     */
    public static final float OUT_FRACTION = 0.3f;

    /** 进场起始缩放。与 {@code MaterialFadeThrough.DEFAULT_START_SCALE} 一致。 */
    public static final float IN_START_SCALE = 0.92f;

    private SidebarTabFadeThrough() {
    }

    /** 退场那一段走到哪了：总进度前 {@link #OUT_FRACTION} 段从 0 到 1，之后一直是 1。 */
    public static float outProgress(float progress) {
        return clamp(progress / OUT_FRACTION);
    }

    /** 进场那一段走到哪了：{@link #OUT_FRACTION} 之前一直是 0，之后从 0 到 1。 */
    public static float inProgress(float progress) {
        return clamp((progress - OUT_FRACTION) / (1f - OUT_FRACTION));
    }

    /** 旧内容在总进度 {@code progress} 处的 alpha。 */
    public static float outAlpha(float progress) {
        return 1f - outProgress(progress);
    }

    /**
     * 旧内容的 alpha，从给定的起始透明度退到 0。
     *
     * <p>连点打断时用得上：上一轮可能正淡到一半，新的一轮要是从 1 重新退，
     * 画面上会先跳亮一下。
     */
    public static float outAlphaFrom(float startAlpha, float progress) {
        return clamp(startAlpha) * outAlpha(progress);
    }

    /** 新内容在总进度 {@code progress} 处的 alpha。 */
    public static float inAlpha(float progress) {
        return inProgress(progress);
    }

    /** 新内容的缩放：{@link #IN_START_SCALE} → 原尺寸。退场不缩放，所以只有这一个方向。 */
    public static float inScale(float progress) {
        return IN_START_SCALE + (1f - IN_START_SCALE) * inProgress(progress);
    }

    /**
     * 退场那一份的缩放：从它「现在」的值回到原尺寸。
     *
     * <p>退场本身不缩放（与 {@code MaterialFadeThrough} 一致），但连点打断时它可能正停在
     * 上一轮进场的半途（比如 0.95）。这时不能一把拉回 1 —— 那一下看得出跳变。
     * 让它跟着淡出慢慢回到原尺寸，两条线一起收。
     */
    public static float outScaleToNatural(float startScale, float progress) {
        return startScale + (1f - startScale) * outProgress(progress);
    }

    /** 退场那一段的时长。 */
    public static int outDuration(int totalMillis) {
        // 1ms 这种退化值拆不出两段：整段给退场，进场 0
        if (totalMillis <= 1) return totalMillis;
        return Math.max(1, Math.round(totalMillis * OUT_FRACTION));
    }

    /** 进场那一段的时长。与 {@link #outDuration} 加起来正好是总时长。 */
    public static int inDuration(int totalMillis) {
        if (totalMillis <= 1) return 0;
        return Math.max(1, totalMillis - outDuration(totalMillis));
    }

    private static float clamp(float value) {
        if (value < 0f) return 0f;
        return Math.min(value, 1f);
    }
}

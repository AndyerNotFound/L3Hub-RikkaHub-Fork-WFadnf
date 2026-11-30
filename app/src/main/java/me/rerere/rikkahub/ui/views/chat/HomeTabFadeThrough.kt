package me.rerere.rikkahub.ui.views.chat

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 侧栏切 Tab 用的 fade through 曲线。
 *
 * fade through 与 crossfade 的差别就在中间那一下：crossfade 是两层同时半透明地叠着，
 * 看起来像「同一层在换颜色」；fade through 是旧的先退干净，再让新的进场 ——
 * 中间有一小段两层都不可见，观感是「换了一层」。所以这里把总进度切成两段：
 * 前 [OUT_FRACTION] 归退场，其余归进场，两段严格不重叠。
 *
 * 数值照仓库里已经在用的 `com.google.android.material.transition.MaterialFadeThrough`：
 * - 退场只淡出，不缩放（那个类的 `ScaleProvider.setScaleOnDisappear(false)`）
 * - 进场从 [IN_START_SCALE]（0.92）放大到原尺寸
 * - 时长取 `motionDurationLong1`，本类不写死，由调用方按动画档位传进来
 *
 * 为什么不用 Compose 的 `FadeThroughNavigationTransitions`：那套的 0.8 / 1.05
 * 是给整屏目的地切换用的，套在一整列会话上会从 0.8 缩到中间再涨回来，边缘空出一大圈。
 * 侧栏的会话列表是屏幕的一块区域，用 View 库这一版 0.92、退场不缩，才贴这个尺寸。
 *
 * 抽成不碰 View 的纯计算类是为了能单独测：曲线对不对，看「中间有没有那一小段空」就够了，
 * 不用起一个真的 `RecyclerView`。
 */
object HomeTabFadeThrough {

    /**
     * 退场占的比例。
     *
     * M3 的 fade through 是 90ms 退场 + 210ms 进场，总 300ms；90 / 300 = 0.3。
     * 换成别的总时长时，两段的时长由 [outDuration] / [inDuration] 按同一比例拆。
     */
    const val OUT_FRACTION: Float = 0.3f

    /** 进场起始缩放。与 `MaterialFadeThrough.DEFAULT_START_SCALE` 一致。 */
    const val IN_START_SCALE: Float = 0.92f

    /** 退场那一段走到哪了：总进度前 [OUT_FRACTION] 段从 0 到 1，之后一直是 1。 */
    @JvmStatic
    fun outProgress(progress: Float): Float = clamp(progress / OUT_FRACTION)

    /** 进场那一段走到哪了：[OUT_FRACTION] 之前一直是 0，之后从 0 到 1。 */
    @JvmStatic
    fun inProgress(progress: Float): Float = clamp((progress - OUT_FRACTION) / (1f - OUT_FRACTION))

    /** 旧内容在总进度 [progress] 处的 alpha。 */
    @JvmStatic
    fun outAlpha(progress: Float): Float = 1f - outProgress(progress)

    /**
     * 旧内容的 alpha，从给定的起始透明度退到 0。
     *
     * 连点打断时用得上：上一轮可能正淡到一半，新的一轮要是从 1 重新退，
     * 画面上会先跳亮一下。
     */
    @JvmStatic
    fun outAlphaFrom(startAlpha: Float, progress: Float): Float = clamp(startAlpha) * outAlpha(progress)

    /** 新内容在总进度 [progress] 处的 alpha。 */
    @JvmStatic
    fun inAlpha(progress: Float): Float = inProgress(progress)

    /** 新内容的缩放：[IN_START_SCALE] → 原尺寸。退场不缩放，所以只有这一个方向。 */
    @JvmStatic
    fun inScale(progress: Float): Float = IN_START_SCALE + (1f - IN_START_SCALE) * inProgress(progress)

    /**
     * 退场那一份的缩放：从它「现在」的值回到原尺寸。
     *
     * 退场本身不缩放（与 `MaterialFadeThrough` 一致），但连点打断时它可能正停在
     * 上一轮进场的半途（比如 0.95）。这时不能一把拉回 1 —— 那一下看得出跳变。
     * 让它跟着淡出慢慢回到原尺寸，两条线一起收。
     */
    @JvmStatic
    fun outScaleToNatural(startScale: Float, progress: Float): Float =
        startScale + (1f - startScale) * outProgress(progress)

    /** 退场那一段的时长。 */
    @JvmStatic
    fun outDuration(totalMillis: Int): Int {
        // 1ms 这种退化值拆不出两段：整段给退场，进场 0
        if (totalMillis <= 1) return totalMillis
        return max(1, (totalMillis * OUT_FRACTION).roundToInt())
    }

    /** 进场那一段的时长。与 [outDuration] 加起来正好是总时长。 */
    @JvmStatic
    fun inDuration(totalMillis: Int): Int {
        if (totalMillis <= 1) return 0
        return max(1, totalMillis - outDuration(totalMillis))
    }

    private fun clamp(value: Float): Float = value.coerceIn(0f, 1f)
}

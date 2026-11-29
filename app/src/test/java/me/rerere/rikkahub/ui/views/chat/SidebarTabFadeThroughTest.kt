package me.rerere.rikkahub.ui.views.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 侧栏切 Tab 的 fade through 曲线。
 *
 * 这个过渡最容易写错的地方只有一处：两段必须**不重叠**。写成 crossfade 的话，
 * 中间那一下两层都半透明地叠着，看着像同一层在换颜色，而不是「换了一层」。
 * 所以这里的断言几乎都在盯那一段空档。
 */
class SidebarTabFadeThroughTest {

    private val epsilon = 1e-4f

    @Test
    fun `outgoing is gone before incoming starts`() {
        // 分界点：旧的已经退干净，新的还没开始
        val atBoundary = SidebarTabFadeThrough.OUT_FRACTION
        assertEquals(0f, SidebarTabFadeThrough.outAlpha(atBoundary), epsilon)
        assertEquals(0f, SidebarTabFadeThrough.inAlpha(atBoundary), epsilon)
    }

    @Test
    fun `the two halves never overlap`() {
        var step = 0
        while (step <= 1000) {
            val progress = step / 1000f
            val bothVisible = SidebarTabFadeThrough.outAlpha(progress) > epsilon &&
                SidebarTabFadeThrough.inAlpha(progress) > epsilon
            assertFalse("progress=$progress 两层同时可见了，那就成了 crossfade", bothVisible)
            step++
        }
    }

    @Test
    fun `outgoing fades out completely inside its own half`() {
        assertEquals(1f, SidebarTabFadeThrough.outAlpha(0f), epsilon)
        val midway = SidebarTabFadeThrough.outAlpha(SidebarTabFadeThrough.OUT_FRACTION * 0.5f)
        assertTrue(midway in 0f..1f)
        // 过了分界点就一直是 0，不会又亮回来
        assertEquals(0f, SidebarTabFadeThrough.outAlpha(0.9f), epsilon)
        assertEquals(0f, SidebarTabFadeThrough.outAlpha(1f), epsilon)
    }

    @Test
    fun `incoming ends fully opaque at the original scale`() {
        assertEquals(1f, SidebarTabFadeThrough.inAlpha(1f), epsilon)
        assertEquals(1f, SidebarTabFadeThrough.inScale(1f), epsilon)
        // 起点比原尺寸小一点：新的从内往外长出来
        assertEquals(
            SidebarTabFadeThrough.IN_START_SCALE,
            SidebarTabFadeThrough.inScale(SidebarTabFadeThrough.OUT_FRACTION),
            epsilon,
        )
        // 与 MaterialFadeThrough 的 DEFAULT_START_SCALE 对齐：不是 0.8
        assertEquals(0.92f, SidebarTabFadeThrough.IN_START_SCALE, epsilon)
    }

    @Test
    fun `incoming only grows, never overshoots`() {
        // 退场那一份不缩放，进场这一份从 0.92 单调涨到 1，中途不越过 1
        var previous = -1f
        var step = 0
        while (step <= 100) {
            val progress = step / 100f
            val scale = SidebarTabFadeThrough.inScale(progress)
            assertTrue("progress=$progress 缩放倒退了", scale >= previous - epsilon)
            assertTrue("progress=$progress 缩放越过了原尺寸", scale <= 1f + epsilon)
            previous = scale
            step++
        }
    }

    @Test
    fun `interrupted outgoing settles back to the natural scale`() {
        // 打断时它可能正停在上一轮进场的半途（0.95）：不能一把拉回 1，要跟着淡出慢慢回去
        assertEquals(0.95f, SidebarTabFadeThrough.outScaleToNatural(0.95f, 0f), epsilon)
        assertEquals(1f, SidebarTabFadeThrough.outScaleToNatural(0.95f, 1f), epsilon)
        // 已经停在原尺寸时，整条线都是原尺寸 —— 退场不该有缩放
        assertEquals(1f, SidebarTabFadeThrough.outScaleToNatural(1f, 0f), epsilon)
        assertEquals(1f, SidebarTabFadeThrough.outScaleToNatural(1f, 1f), epsilon)
    }

    @Test
    fun `durations split like the m3 fade through`() {
        // 90ms 退场 + 210ms 进场，总 300ms
        assertEquals(90, SidebarTabFadeThrough.outDuration(300))
        assertEquals(210, SidebarTabFadeThrough.inDuration(300))
    }

    @Test
    fun `durations always add up to the total`() {
        // 含 1ms 这种退化值：整段给退场，进场 0，和仍是总时长
        listOf(1, 2, 60, 140, 180, 300, 420, 1000).forEach { total ->
            assertEquals(
                "total=$total 两段加起来对不上总时长",
                total,
                SidebarTabFadeThrough.outDuration(total) + SidebarTabFadeThrough.inDuration(total),
            )
        }
    }

    @Test
    fun `progress outside zero to one is clamped`() {
        assertEquals(1f, SidebarTabFadeThrough.outAlpha(-1f), epsilon)
        assertEquals(0f, SidebarTabFadeThrough.outAlpha(2f), epsilon)
        assertEquals(1f, SidebarTabFadeThrough.inAlpha(2f), epsilon)
    }

    @Test
    fun `interrupted fade keeps its starting alpha`() {
        // 连点打断：上一轮退到 0.6，新一轮从 0.6 接着退，不能先跳回 1
        assertEquals(0.6f, SidebarTabFadeThrough.outAlphaFrom(0.6f, 0f), epsilon)
        assertEquals(0f, SidebarTabFadeThrough.outAlphaFrom(0.6f, 1f), epsilon)
        // 中途始终不超过起点，也就不会出现「先亮一下」
        var step = 0
        while (step <= 100) {
            val progress = step / 100f
            assertTrue(
                "progress=$progress 退场透明度超过了起点",
                SidebarTabFadeThrough.outAlphaFrom(0.6f, progress) <= 0.6f + epsilon,
            )
            step++
        }
    }

    @Test
    fun `outAlphaFrom clamps a bogus start`() {
        // 起始值来自被打断那一刻的 View，理论上在 0..1，兜一层别让 alpha 越界
        assertEquals(1f, SidebarTabFadeThrough.outAlphaFrom(3f, 0f), epsilon)
        assertEquals(0f, SidebarTabFadeThrough.outAlphaFrom(-2f, 0f), epsilon)
    }
}

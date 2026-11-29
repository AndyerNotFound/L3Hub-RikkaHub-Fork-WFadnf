package me.rerere.rikkahub.ui.views.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户气泡四角解算：单条 / 多条·首 / 多条·中 / 多条·尾四种拼接态。
 *
 * 角位顺序固定为 [TL, TR, BR, BL]：TOP_START=0, TOP_END=1, BOTTOM_END=2, BOTTOM_START=3。
 * 这里钉住「哪种拼接态让哪只角变尖」，以及静止 / 按下两档半径与插值、dp→px。
 */
class UserBubbleShapeTest {

    private fun sharp(joinedToPrevious: Boolean, joinedToNext: Boolean): BooleanArray =
        UserBubbleShape.sharpCorners(joinedToPrevious, joinedToNext)

    // ---- 四种拼接态的尖角分布 ----

    @Test
    fun `single message keeps top-left and bottom-right sharp`() {
        val s = sharp(joinedToPrevious = false, joinedToNext = false)
        assertTrue(s[UserBubbleShape.TOP_START])   // 左上 尖
        assertFalse(s[UserBubbleShape.TOP_END])    // 右上 圆
        assertTrue(s[UserBubbleShape.BOTTOM_END])  // 右下 尖
        assertFalse(s[UserBubbleShape.BOTTOM_START]) // 左下 圆
    }

    @Test
    fun `group top keeps only top-left round`() {
        // 多条·首：右上 + 右下 + 左下 尖，左上留圆角当开口
        val s = sharp(joinedToPrevious = false, joinedToNext = true)
        assertFalse(s[UserBubbleShape.TOP_START])
        assertTrue(s[UserBubbleShape.TOP_END])
        assertTrue(s[UserBubbleShape.BOTTOM_END])
        assertTrue(s[UserBubbleShape.BOTTOM_START])
    }

    @Test
    fun `group middle is sharp on all four corners`() {
        val s = sharp(joinedToPrevious = true, joinedToNext = true)
        assertTrue(s[UserBubbleShape.TOP_START])
        assertTrue(s[UserBubbleShape.TOP_END])
        assertTrue(s[UserBubbleShape.BOTTOM_END])
        assertTrue(s[UserBubbleShape.BOTTOM_START])
    }

    @Test
    fun `group bottom keeps only bottom-left round`() {
        // 多条·尾：左上 + 右上 + 右下 尖，左下留圆角收尾
        val s = sharp(joinedToPrevious = true, joinedToNext = false)
        assertTrue(s[UserBubbleShape.TOP_START])
        assertTrue(s[UserBubbleShape.TOP_END])
        assertTrue(s[UserBubbleShape.BOTTOM_END])
        assertFalse(s[UserBubbleShape.BOTTOM_START])
    }

    // ---- 半径映射 ----

    @Test
    fun `resting radius maps round to round dp and sharp to sharp dp`() {
        val s = sharp(joinedToPrevious = false, joinedToNext = false) // 单条
        val r = UserBubbleShape.restingRadiusDp(
            s, UserBubbleShape.ROUND_RADIUS_DP, UserBubbleShape.SHARP_RADIUS_DP)
        assertEquals(UserBubbleShape.SHARP_RADIUS_DP, r[UserBubbleShape.TOP_START], 1e-4f)
        assertEquals(UserBubbleShape.ROUND_RADIUS_DP, r[UserBubbleShape.TOP_END], 1e-4f)
        assertEquals(UserBubbleShape.SHARP_RADIUS_DP, r[UserBubbleShape.BOTTOM_END], 1e-4f)
        assertEquals(UserBubbleShape.ROUND_RADIUS_DP, r[UserBubbleShape.BOTTOM_START], 1e-4f)
    }

    @Test
    fun `pressed radius collapses only round corners and leaves sharp untouched`() {
        val s = sharp(joinedToPrevious = true, joinedToNext = true) // 多条·中：四角全尖
        val allSharp = UserBubbleShape.pressedRadiusDp(
            s, UserBubbleShape.ROUND_RADIUS_DP, UserBubbleShape.SHARP_RADIUS_DP)
        for (radius in allSharp) {
            assertEquals(UserBubbleShape.SHARP_RADIUS_DP, radius, 1e-4f)
        }

        val round = sharp(joinedToPrevious = false, joinedToNext = false) // 单条，含两只圆角
        val pressed = UserBubbleShape.pressedRadiusDp(
            round, UserBubbleShape.ROUND_RADIUS_DP, UserBubbleShape.SHARP_RADIUS_DP)
        // 圆角收到按下档（8dp），尖角仍是 7dp
        assertEquals(UserBubbleShape.PRESSED_ROUND_RADIUS_DP, pressed[UserBubbleShape.TOP_END], 1e-4f)
        assertEquals(UserBubbleShape.PRESSED_ROUND_RADIUS_DP, pressed[UserBubbleShape.BOTTOM_START], 1e-4f)
        assertEquals(UserBubbleShape.SHARP_RADIUS_DP, pressed[UserBubbleShape.TOP_START], 1e-4f)
        assertEquals(UserBubbleShape.SHARP_RADIUS_DP, pressed[UserBubbleShape.BOTTOM_END], 1e-4f)
    }

    // ---- 插值与像素换算 ----

    @Test
    fun `lerp interpolates and clamps t into zero to one`() {
        val from = floatArrayOf(22f, 22f, 22f, 22f)
        val to = floatArrayOf(8f, 8f, 8f, 8f)
        val half = UserBubbleShape.lerpDp(from, to, 0.5f)
        assertEquals(15f, half[0], 1e-4f)

        val below = UserBubbleShape.lerpDp(from, to, -3f)
        assertEquals(22f, below[0], 1e-4f)

        val above = UserBubbleShape.lerpDp(from, to, 4f)
        assertEquals(8f, above[0], 1e-4f)
    }

    @Test
    fun `toPx scales by density and clamps negatives`() {
        val px = UserBubbleShape.toPx(floatArrayOf(22f, 8f, 0f, -5f), 3f)
        assertEquals(66f, px[0], 1e-4f)
        assertEquals(24f, px[1], 1e-4f)
        assertEquals(0f, px[2], 1e-4f)
        assertEquals(0f, px[3], 1e-4f)
    }
}

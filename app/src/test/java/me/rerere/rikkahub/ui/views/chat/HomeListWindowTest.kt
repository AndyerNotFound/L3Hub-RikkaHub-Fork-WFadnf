package me.rerere.rikkahub.ui.views.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话列表的窗口裁剪。
 *
 * 这一层最容易出的两个错都不是崩溃，而是「看着不对劲」：
 * 该留的会话被藏了（用户找不到旧会话），或者该裁的没裁（首帧仍然很慢）。
 * 所以下面每一条都盯具体数量与顺序。
 */
class HomeListWindowTest {

    private fun date(key: String) = HomeRow.dateHeader(key, key, false)

    private fun chat(id: String) =
        HomeRow.conversation(id, id, false, HomeRow.Status.DONE, false, 2)

    /** 一个日期段 + n 条会话。 */
    private fun section(out: MutableList<HomeRow>, key: String, conversations: Int) {
        out.add(date(key))
        for (i in 0 until conversations) out.add(chat("$key-$i"))
    }

    @Test
    fun `short list is left alone`() {
        val rows = ArrayList<HomeRow>()
        section(rows, "w1", 3)
        section(rows, "w2", 2)

        val windowed = HomeListWindow.apply(rows, false)

        assertEquals(rows, windowed)
        assertFalse(HomeListWindow.hasMore(rows))
    }

    @Test
    fun `each section keeps only the eight most recent`() {
        val rows = ArrayList<HomeRow>()
        section(rows, "w1", 20)

        val windowed = HomeListWindow.apply(rows, false)

        // 1 个标题 + 8 条会话 + 1 行「查看更多」
        assertEquals(10, windowed.size)
        assertEquals(HomeRow.Kind.DATE_HEADER, windowed[0].kind)
        for (i in 1..8) {
            assertEquals(HomeRow.Kind.CONVERSATION, windowed[i].kind)
            assertEquals("w1-${i - 1}", windowed[i].conversationId)
        }
        assertEquals(HomeRow.Kind.MORE, windowed[9].kind)
        assertTrue(HomeListWindow.hasMore(rows))
    }

    @Test
    fun `only the four most recent sections are shown`() {
        val rows = ArrayList<HomeRow>()
        for (i in 0 until 6) section(rows, "w$i", 2)

        val windowed = HomeListWindow.apply(rows, false)

        // 4 个段 × (标题 + 2 条) = 12，末尾再折一行「查看更多」
        assertEquals(13, windowed.size)
        assertEquals(HomeRow.Kind.MORE, windowed[12].kind)
        // 前四个段的标题都在，后两个段的标题不出现
        assertTrue(containsLabel(windowed, "w0"))
        assertTrue(containsLabel(windowed, "w3"))
        assertFalse(containsLabel(windowed, "w4"))
        assertFalse(containsLabel(windowed, "w5"))
    }

    @Test
    fun `expanding returns everything`() {
        val rows = ArrayList<HomeRow>()
        for (i in 0 until 6) section(rows, "w$i", 12)

        assertEquals(rows, HomeListWindow.apply(rows, true))
    }

    @Test
    fun `more row sits inside its section`() {
        val rows = ArrayList<HomeRow>()
        section(rows, "w1", 10)
        section(rows, "w2", 10)

        val windowed = HomeListWindow.apply(rows, false)

        // w1 的「查看更多」要在 w2 的标题之前 —— 否则它看着像 w2 的尾巴
        val firstMore = indexOfKind(windowed, HomeRow.Kind.MORE, 0)
        val secondHeader = indexOfLabel(windowed, "w2")
        assertTrue(firstMore in 1 until secondHeader)
    }

    @Test
    fun `more rows have distinct keys`() {
        val rows = ArrayList<HomeRow>()
        section(rows, "w1", 10)
        section(rows, "w2", 10)

        val windowed = HomeListWindow.apply(rows, false)

        // DiffUtil 按 key 认行：两个「查看更多」同名会被认成同一行来回搬
        val keys = windowed.filter { it.kind == HomeRow.Kind.MORE }.map { it.key }
        assertEquals(2, keys.size)
        assertFalse(keys[0] == keys[1])
    }

    @Test
    fun `empty list stays empty`() {
        assertTrue(HomeListWindow.apply(emptyList(), false).isEmpty())
        assertFalse(HomeListWindow.hasMore(emptyList()))
    }

    private fun containsLabel(rows: List<HomeRow>, label: String): Boolean =
        indexOfLabel(rows, label) >= 0

    private fun indexOfLabel(rows: List<HomeRow>, label: String): Int =
        rows.indexOfFirst { it.label == label }

    private fun indexOfKind(rows: List<HomeRow>, kind: HomeRow.Kind, from: Int): Int {
        for (i in from until rows.size) if (rows[i].kind == kind) return i
        return -1
    }
}

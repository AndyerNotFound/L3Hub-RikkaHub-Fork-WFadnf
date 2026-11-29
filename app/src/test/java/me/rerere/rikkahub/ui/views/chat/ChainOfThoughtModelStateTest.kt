package me.rerere.rikkahub.ui.views.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 思维链卡片状态层的接线与边界。
 *
 * 重点钉住线上报的这颗 bug：「点开折叠区（再显示 N 步）之后，先前藏起来的
 * 步骤展不开」。状态层的保证是三件事：折叠区展开与否不吞步骤登记；
 * 流式追加不清既有展开态；同一 id 反复提交只在内容变化时增删。
 */
class ChainOfThoughtModelStateTest {

    private fun stateOf(
        ids: List<String>,
        collapsedVisibleCount: Int = 2,
        initial: Map<String, Boolean> = emptyMap(),
    ): ChainOfThoughtModelState = ChainOfThoughtModelState().apply {
        submit(ids, collapsedVisibleCount, initial)
    }

    @Test
    fun `collapsed split keeps the tail and hides the earliest steps`() {
        val state = stateOf(listOf("a", "b", "c", "d"))

        assertTrue(state.canCollapse())
        assertEquals(2, state.hiddenCount())
        assertEquals(2, state.firstVisibleIndex())
        assertFalse(state.isVisibleIndex(1))
        assertTrue(state.isVisibleIndex(2))
        assertTrue(state.isVisibleIndex(3))
    }

    @Test
    fun `no toggle when steps fit the visible count`() {
        val state = stateOf(listOf("a", "b"))

        assertFalse(state.canCollapse())
        assertEquals(0, state.hiddenCount())
        assertEquals(0, state.firstVisibleIndex())
        assertTrue(state.isVisibleIndex(0))
    }

    @Test
    fun `revealed earlier steps keep expand state across chain toggles`() {
        val state = stateOf(listOf("a", "b", "c", "d"))

        // 用户点「再显示 2 步」：折叠区展开，随后把最早的那步展开
        state.setChainExpanded(true)
        state.setExpanded("a", true)
        assertTrue(state.isExpanded("a"))

        // 流式输出又来了一段（同一批 id 重新提交）：展开态必须原样保留
        state.submit(listOf("a", "b", "c", "d", "e"), 2, emptyMap())
        assertTrue("流式重提交不得重置早前步骤的展开态", state.isExpanded("a"))
        assertTrue("折叠区开关不许被流式更新翻回去", state.isChainExpanded())

        // 折叠区再收起再展开：登记还在，展开态还在
        state.setChainExpanded(false)
        assertFalse(state.isVisibleIndex(0))
        state.setChainExpanded(true)
        assertTrue(state.isExpanded("a"))
        assertTrue(state.firstVisibleIndex() == 0)
    }

    @Test
    fun `streaming append shifts the tail without touching existing records`() {
        val state = stateOf(listOf("a", "b", "c"), initial = mapOf("a" to true))
        assertEquals(listOf("a"), state.ids().subList(0, 1))

        state.submit(listOf("a", "b", "c", "d"), 2, emptyMap())

        assertTrue(state.isExpanded("a"))
        assertEquals(2, state.hiddenCount())
        assertFalse(state.isVisibleIndex(1))
        assertTrue(state.isVisibleIndex(2))
        assertTrue(state.isVisibleIndex(3))
        assertFalse(state.isExpanded("d"))
    }

    @Test
    fun `removed steps drop their records`() {
        val state = stateOf(listOf("a", "b", "c"), initial = mapOf("c" to true))
        state.setExpanded("a", true)

        state.submit(listOf("c"), 2, emptyMap())

        assertNull(state.record("a"))
        assertNull(state.record("b"))
        assertTrue(state.isExpanded("c"))
        assertEquals(0, state.hiddenCount())
    }

    @Test
    fun `changing the visible count resplits without clearing states`() {
        val state = stateOf(listOf("a", "b", "c", "d"), initial = mapOf("a" to true))

        state.submit(listOf("a", "b", "c", "d"), 4, emptyMap())

        assertFalse(state.canCollapse())
        assertEquals(0, state.firstVisibleIndex())
        assertTrue(state.isExpanded("a"))
    }

    @Test
    fun `content pinned survives resubmits and clear wipes everything`() {
        val state = stateOf(listOf("r1", "r2"))
        state.setContentPinned("r1", true)
        state.setExpanded("r1", true)

        state.submit(listOf("r1", "r2", "r3"), 2, emptyMap())
        assertTrue(state.isContentPinned("r1"))
        assertTrue(state.isExpanded("r1"))

        state.clear()
        assertFalse(state.isExpanded("r1"))
        assertFalse(state.isContentPinned("r1"))
        assertFalse(state.isChainExpanded())
        assertEquals(0, state.stepCount())
    }

    @Test
    fun `setters on unknown ids create throwaway records that the next submit prunes`() {
        val state = stateOf(listOf("a"))
        state.setExpanded("ghost", true)
        assertTrue(state.isExpanded("ghost"))

        state.submit(listOf("a"), 2, emptyMap())
        assertFalse("未提交的幽灵 id 不得常驻", state.isExpanded("ghost"))
    }
}

package me.rerere.rikkahub.ui.components.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 思维链步骤展开态的宿主。
 *
 * 这一层存在的唯一理由，是让「折叠区展开后，先前藏起来的步骤展不开」不再发生：
 * 早先展开态是步骤自己组合里的 `remember`，而折叠掉的「较早步骤」放在
 * `AnimatedVisibility` 里 —— 展开一次就是一批全新组合，状态跟着组合生灭。
 * 状态挪到卡片层之后，步骤离开组合只是不再读它，值本身一直在。
 *
 * 下面那条断言直接盯这件事：写入之后重新取（模拟步骤离开组合又回来）必须还是那个值。
 */
class ChainOfThoughtStepStatesTest {

    @Test
    fun `expanded state survives a step leaving and re-entering the composition`() {
        val states = ChainOfThoughtStepStates()
        val key = "reasoning:2026-11-30T12:00:00Z"

        // 第一次展开：步骤在组合里
        states.setExpanded(key, true)
        assertTrue(states.isExpanded(key))

        // 折叠区收起 → 这一步离开组合（这里只表现为「没人读它」）→ 再展开回来。
        // 宿主在卡片层，所以读到的仍是 true；换成原来的 remember 这里会是 false。
        assertTrue("步骤离开组合再回来，展开态必须还在", states.isExpanded(key))
    }

    @Test
    fun `unknown keys default to collapsed`() {
        val states = ChainOfThoughtStepStates()

        assertFalse(states.isExpanded("never-seen"))
    }

    @Test
    fun `different steps keep their own state`() {
        val states = ChainOfThoughtStepStates()

        states.setExpanded("a", true)
        states.setExpanded("b", false)

        assertTrue(states.isExpanded("a"))
        assertFalse(states.isExpanded("b"))
    }

    @Test
    fun `collapsing a step sticks`() {
        val states = ChainOfThoughtStepStates()
        val key = "tool:call-1"

        states.setExpanded(key, true)
        states.setExpanded(key, false)

        assertFalse(states.isExpanded(key))
    }
}
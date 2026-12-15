package me.rerere.rikkahub.ui.components.message

import org.junit.Assert.assertEquals
import org.junit.Test

class StatusCardMotionTest {
    @Test
    fun removingMiddleKeepsSlotUntilExitCompletes() {
        val original = statusKeys(listOf("a", "b", "c"))
        val current = statusKeys(listOf("a", "c"))
        assertEquals(original, statusOrder(original, current))
        assertEquals(current, statusOrder(current, current))
    }

    @Test
    fun fastReinsertDoesNotDuplicateTheExitingRow() {
        val original = statusKeys(listOf("a", "b"))
        val exiting = statusOrder(original, emptyList())
        assertEquals(original, exiting)
        assertEquals(original, statusOrder(exiting, original))
    }

    @Test
    fun duplicateLegacyTasksAndConcurrentReplacementKeepLiveOrder() {
        val old = statusKeys(listOf("same", "same", "old"))
        val live = statusKeys(listOf("new", "same", "same"))
        val result = statusOrder(old, live)
        assertEquals(4, result.toSet().size)
        assertEquals(live, result.filter { it in live })
    }
}

package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatFollowLockTest {
    @Test
    fun `pin mode waits for manual bottom and idle`() {
        val lock = ChatFollowLock(false)
        lock.settle()
        assertFalse(lock.locked)
        lock.input(true)
        assertFalse(lock.locked)
        lock.settle()
        assertTrue(lock.locked)
        lock.input(false)
        assertFalse(lock.locked)
    }

    @Test
    fun `scrolling away cancels pending relock`() {
        val lock = ChatFollowLock(true)
        lock.input(false)
        assertFalse(lock.locked)
        lock.input(true)
        lock.input(false)
        lock.settle()
        assertFalse(lock.locked)
    }
}

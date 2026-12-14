package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewChatPullTest {
    private val pull = NewChatPull(300f, 12f)

    @Test
    fun `separate pulls and non-touch scroll never add up`() {
        assertEquals(0f, pull.drag(-400f), 0f)
        pull.begin()
        pull.drag(-299f)
        assertFalse(pull.finish(true))
        pull.begin()
        pull.drag(-1f)
        assertFalse(pull.finish(true))
    }

    @Test
    fun `tiny reversal after threshold still creates exactly once`() {
        pull.begin()
        pull.drag(-300f)
        pull.drag(12f)
        assertTrue(pull.armed)
        assertTrue(pull.finish(true))
        assertFalse(pull.finish(true))
    }

    @Test
    fun `intentional reversal disarms and passes excess to list`() {
        pull.begin()
        pull.drag(-350f)
        pull.drag(13f)
        assertFalse(pull.armed)
        assertEquals(287f, pull.drag(400f), 0f)
        assertFalse(pull.finish(true))
    }

    @Test
    fun `cancellation or leaving bottom invalidates armed gesture`() {
        pull.begin()
        pull.drag(-300f)
        assertFalse(pull.finish(false))
        assertEquals(0f, pull.drag(-300f), 0f)
        assertFalse(pull.finish(true))
    }
}

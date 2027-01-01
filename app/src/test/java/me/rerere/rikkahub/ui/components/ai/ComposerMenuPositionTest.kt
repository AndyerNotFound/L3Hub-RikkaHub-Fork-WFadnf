package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerMenuPositionTest {
    @Test
    fun eachFrameCoversItsTriggerAndKeepsTheOutsideCornerFixed() {
        val safe = IntRect(12, 36, 388, 500)
        val left = IntRect(20, 444, 68, 492)
        val right = IntRect(332, 444, 380, 492)
        for (size in listOf(IntSize(48, 48), IntSize(160, 128), IntSize(300, 260))) {
            assertEquals(IntOffset(20, 492 - size.height), composerMenuOffset(left, size, safe))
            assertEquals(IntOffset(380 - size.width, 492 - size.height), composerMenuOffset(right, size, safe))
        }
    }

    @Test
    fun wideModelPillStartsAtItsMeasuredWidthBeforeNarrowing() {
        val safe = IntRect(8, 32, 592, 720)
        val model = IntRect(60, 664, 500, 700)
        assertEquals(IntOffset(60, 664), composerMenuOffset(model, IntSize(440, 36), safe))
        assertEquals(IntOffset(60, 440), composerMenuOffset(model, IntSize(300, 260), safe))
    }

    @Test
    fun narrowWindowsAndPartiallyClippedTriggersStayInsideSafeBounds() {
        val safe = IntRect(4, 32, 196, 232)
        val full = IntSize(192, 200)
        assertEquals(IntOffset(4, 32), composerMenuOffset(IntRect(150, 120, 180, 150), full, safe))
        val small = IntSize(132, 80)
        assertEquals(IntOffset(4, 140), composerMenuOffset(IntRect(-8, 184, 28, 220), small, safe))
        assertEquals(IntOffset(64, 152), composerMenuOffset(IntRect(172, 204, 208, 240), small, safe))
    }

    @Test
    fun keyboardMotionKeepsTheSameLocalOriginInBothDirections() {
        for (bottom in listOf(800, 640, 500, 640, 800)) {
            val button = IntRect(332, bottom - 56, 380, bottom - 8)
            val safe = IntRect(12, 36, 388, bottom)
            assertEquals(IntOffset(80, bottom - 268), composerMenuOffset(button, IntSize(300, 260), safe))
        }
    }

    @Test
    fun lateExitCannotRemoveTheOtherMenu() {
        val overlay = ComposerOverlayState()
        val more = ComposerMenuPanel(Animatable(0f))
        val quick = ComposerMenuPanel(Animatable(0f))
        var dismissals = 0
        more.onClosed = { dismissals++ }
        overlay.show(more)
        overlay.show(more)
        overlay.show(quick)
        overlay.release(more)
        assertEquals(1, dismissals)
        assertTrue(overlay.panel === quick)
        overlay.release(quick)
        assertEquals(null, overlay.panel)
    }

    @Test
    fun oneContinuousProgressDrivesOpeningAndReversal() {
        val opening = (0..20).map { ComposerMenuPanel(Animatable(it / 20f)).shown }
        assertEquals(0f, opening.first(), 0f)
        assertEquals(1f, opening.last(), 0f)
        assertTrue(opening.zipWithNext().all { (a, b) -> a < b })
        val closing = (20 downTo 0).map { ComposerMenuPanel(Animatable(it / 20f)).shown }
        assertEquals(opening.asReversed(), closing)
    }
}

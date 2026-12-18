package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerMenuPositionTest {
    @Test
    fun bothEdgesPreserveButtonCoordinatesInsideSurfaceAboveKeyboard() {
        val safe = IntRect(12, 36, 388, 500)
        for (buttonX in listOf(20, 176, 332)) {
            val button = IntRect(buttonX, 444, buttonX + 48, 492)
            var local = IntRect.Zero
            val provider = ComposerMenuPosition(safe, 8) { local = it }
            val offset = provider.calculatePosition(
                button, IntSize(400, 800), LayoutDirection.Ltr, IntSize(316, 260),
            )
            assertEquals(IntOffset((buttonX - 134).coerceIn(12, 72), 240), offset)
            assertEquals(button, local.translate(offset.x + 8, offset.y + 8))
        }
    }

    @Test
    fun splitWindowClampsToStatusBarAndHorizontalInsets() {
        val provider = ComposerMenuPosition(IntRect(4, 32, 196, 232), 8) {}
        assertEquals(
            IntOffset(4, 32),
            provider.calculatePosition(
                IntRect(150, 120, 180, 150), IntSize(200, 240), LayoutDirection.Rtl, IntSize(192, 200),
            ),
        )
    }

    @Test
    fun keyboardMotionKeepsTheSameLocalOriginInBothDirections() {
        for (bottom in listOf(800, 640, 500, 640, 800)) {
            val button = IntRect(332, bottom - 56, 380, bottom - 8)
            var local = IntRect.Zero
            val provider = ComposerMenuPosition(IntRect(12, 36, 388, bottom), 8) { local = it }
            val offset = provider.calculatePosition(
                button, IntSize(400, 800), LayoutDirection.Rtl, IntSize(316, 260),
            )
            assertEquals(IntOffset(72, bottom - 260), offset)
            assertEquals(IntRect(252, 196, 300, 244), local)
        }
    }

    @Test
    fun menuGrowsOutOfComposerContainerInsteadOfCoveringIt() {
        val safe = IntRect(12, 36, 388, 500)
        val container = IntRect(12, 400, 388, 500)
        var local = IntRect.Zero
        val provider = ComposerMenuPosition(safe, 8, container = { container }) { local = it }
        val offset = provider.calculatePosition(
            IntRect(20, 444, 68, 492), IntSize(400, 800), LayoutDirection.Ltr, IntSize(316, 260),
        )
        assertEquals(IntOffset(42, 148), offset)
        assertEquals(IntRect(-38, 244, 338, 344), local)
    }

    @Test
    fun lateExitCannotRemoveTheOtherMenu() {
        val overlay = ComposerOverlayState()
        val more = ComposerMenuPanel(androidx.compose.animation.core.Animatable(0f))
        val quick = ComposerMenuPanel(androidx.compose.animation.core.Animatable(0f))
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
    fun contentStaysContinuousThroughExpansionAndReversal() {
        val path = listOf(0f, 0.12f, 0.25f, 0.5f, 0.75f, 1f, 0.75f, 0.25f, 0f)
        val content = path.map(::composerMenuContentAlpha)
        for (i in 1 until content.size) {
            if (i <= 5) assertTrue(content[i] >= content[i - 1]) else assertTrue(content[i] <= content[i - 1])
        }
        assertEquals(0f, composerMenuContentAlpha(0f), 0f)
        assertEquals(0f, composerMenuContentAlpha(0.12f), 0f)
        assertEquals(1f, composerMenuContentAlpha(1f), 0f)
        assertEquals(0f, composerMenuSurfaceAlpha(0f), 0f)
        assertEquals(1f, composerMenuSurfaceAlpha(0.25f), 0f)
    }
}

package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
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
    fun reversingThroughFadeDoesNotOverlayButtonAndMenuText() {
        val path = listOf(0f, 0.125f, 0.25f, 0.625f, 0.25f, 0.125f, 0f)
        assertEquals(listOf(1f, 0.5f, 0f, 0f, 0f, 0.5f, 1f), path.map(::composerButtonAlpha))
        assertEquals(listOf(0f, 0f, 0f, 0.5f, 0f, 0f, 0f), path.map(::composerContentAlpha))
        assertEquals(1f, composerContentAlpha(1f), 0f)
    }
}

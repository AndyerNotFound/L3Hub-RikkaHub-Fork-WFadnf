package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopBarButtonShapeTest {
    @Test
    fun `connected buttons use 2dp gaps and 4dp inner corners`() {
        assertEquals(2.dp, TopBarConnectedButtonSpacing)
        assertEquals(4.dp, TopBarConnectedButtonInnerCorner)

        val leading = outline(TopBarButtonPosition.Leading, fullWidth = false, pressed = false)
        val middle = outline(TopBarButtonPosition.Middle, fullWidth = false, pressed = false)
        val trailing = outline(TopBarButtonPosition.Trailing, fullWidth = false, pressed = false)

        assertCorner(leading.roundRect.topLeftCornerRadius.x, 22.5f)
        assertCorner(leading.roundRect.bottomLeftCornerRadius.x, 22.5f)
        assertCorner(leading.roundRect.topRightCornerRadius.x, 4f)
        assertCorner(leading.roundRect.bottomRightCornerRadius.x, 4f)
        assertCorner(middle.roundRect.topLeftCornerRadius.x, 4f)
        assertCorner(middle.roundRect.topRightCornerRadius.x, 4f)
        assertCorner(middle.roundRect.bottomLeftCornerRadius.x, 4f)
        assertCorner(middle.roundRect.bottomRightCornerRadius.x, 4f)
        assertCorner(trailing.roundRect.topLeftCornerRadius.x, 4f)
        assertCorner(trailing.roundRect.bottomLeftCornerRadius.x, 4f)
    }

    @Test
    fun `press morphs exposed corners to 4dp while preserving connected corners`() {
        val leading = outline(TopBarButtonPosition.Leading, fullWidth = false, pressed = true)
        val middle = outline(TopBarButtonPosition.Middle, fullWidth = false, pressed = true)
        val trailing = outline(TopBarButtonPosition.Trailing, fullWidth = false, pressed = true)

        assertCorner(leading.roundRect.topLeftCornerRadius.x, 4f)
        assertCorner(trailing.roundRect.topRightCornerRadius.x, 4f)
        listOf(
            middle.roundRect.topLeftCornerRadius.x,
            middle.roundRect.topRightCornerRadius.x,
            middle.roundRect.bottomLeftCornerRadius.x,
            middle.roundRect.bottomRightCornerRadius.x,
        ).forEach { assertCorner(it, 4f) }
    }

    @Test
    fun `full width buttons keep square exposed corners at rest`() {
        val leading = outline(TopBarButtonPosition.Leading, fullWidth = true, pressed = false)
        val trailing = outline(TopBarButtonPosition.Trailing, fullWidth = true, pressed = false)

        assertCorner(leading.roundRect.topLeftCornerRadius.x, 0f)
        assertCorner(trailing.roundRect.topRightCornerRadius.x, 0f)
        assertCorner(leading.roundRect.topRightCornerRadius.x, 4f)
        assertCorner(trailing.roundRect.topLeftCornerRadius.x, 4f)
    }

    private fun outline(
        position: TopBarButtonPosition,
        fullWidth: Boolean,
        pressed: Boolean,
    ): Outline.Rounded {
        val outline = topBarButtonShape(position, fullWidth, pressed).createOutline(
            size = Size(45f, 45f),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f),
        )
        assertTrue("Expected a rounded rectangle outline", outline is Outline.Rounded)
        return outline as Outline.Rounded
    }

    private fun assertCorner(actual: Float, expected: Float) {
        assertEquals(expected, actual, 0.001f)
    }
}

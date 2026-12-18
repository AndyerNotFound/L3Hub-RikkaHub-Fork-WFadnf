package me.rerere.rikkahub.ui.components.fab

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FabWheelGeometryTest {
    @Test
    fun fabStripHeightCoversDockAndAddsToExistingInsets() {
        assertEquals(89f, FabStripHeight.value, 0.001f)
        assertEquals(FabDockOffset + 28.dp + FabStripPadding, FabStripHeight)
        val base = WindowInsets(0, 24, 0, 10)
        val density = Density(1f)
        val insets = base.withAppFabStrip()
        assertEquals(24, insets.getTop(density))
        assertEquals(10, base.getBottom(density))
        assertEquals(99, insets.getBottom(density))
    }

    @Test
    fun everySlotIsSymmetricOrderedAndSelectable() {
        for (count in 1..8) {
            for (radius in listOf(96f, 132f, 396f)) {
                val centers = wheelCenters(count, radius)
                assertEquals(count, centers.size)
                centers.forEachIndexed { index, point ->
                    val mirror = centers[centers.lastIndex - index]
                    assertEquals(-point.x, mirror.x, 0.001f)
                    assertEquals(point.y, mirror.y, 0.001f)
                    assertTrue(point.y <= 0f)
                    assertFalse(isVoiceTarget(point, radius, hasItems = true))
                    assertEquals(index, wheelTarget(centers, point, radius))
                    if (index > 0) {
                        assertTrue(point.x > centers[index - 1].x)
                        assertTrue((point - centers[index - 1]).getDistance() > radius * 0.39f)
                    }
                }
            }
        }
    }

    @Test
    fun voiceStartsOnlyBeyondTheTopButtonAndNotOnDiagonalDrags() {
        val radius = 120f
        val top = Offset(0f, -radius)
        assertEquals(2, wheelTarget(wheelCenters(5, radius), top, radius))
        assertFalse(isVoiceTarget(top * 1.25f, radius, hasItems = true))
        assertTrue(isVoiceTarget(top * 1.5f, radius, hasItems = true))
        assertFalse(isVoiceTarget(Offset(radius, -2 * radius), radius, hasItems = true))
        assertFalse(isVoiceTarget(Offset.Zero, radius, hasItems = false))
        assertTrue(isVoiceTarget(top, radius, hasItems = false))
    }

    @Test
    fun centerDownwardAndOutOfReachCancel() {
        val centers = wheelCenters(8, 120f)
        for (point in listOf(Offset.Zero, Offset(0f, 120f), Offset(0f, -210f))) {
            assertNull(wheelTarget(centers, point, 120f))
        }
        assertNull(wheelTarget(emptyList(), Offset(0f, -120f), 120f))
    }
}

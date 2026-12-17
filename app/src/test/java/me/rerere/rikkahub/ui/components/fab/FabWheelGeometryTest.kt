package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FabWheelGeometryTest {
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
    fun centerDownwardAndOutOfReachCancel() {
        val centers = wheelCenters(8, 120f)
        for (point in listOf(Offset.Zero, Offset(0f, 120f), Offset(0f, -210f))) {
            assertNull(wheelTarget(centers, point, 120f))
        }
        assertNull(wheelTarget(emptyList(), Offset(0f, -120f), 120f))
    }
}

package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.graphics.lerp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FabStripGeometryTest {
    @Test
    fun sideCentersSitInReadingOrderAndMirrorAroundTheFab() {
        val centers = (0 until 4).map { fabSideCenterDp(it) }
        for (index in 1 until centers.size) {
            assertTrue(centers[index] > centers[index - 1])
        }
        val fabCenter = fabRowWidthDp() / 2f
        assertEquals(fabCenter - centers[1], centers[2] - fabCenter, 0.01f)
        assertEquals(fabCenter - centers[0], centers[3] - fabCenter, 0.01f)
        assertTrue(fabRowWidthDp() > centers.last())
    }

    @Test
    fun highlightFollowsTheSwipeAndStopsAtTheEnds() {
        assertEquals(fabSideCenterDp(0), fabHighlightDp(0f), 0.001f)
        assertEquals(fabSideCenterDp(3), fabHighlightDp(3f), 0.001f)
        assertEquals(
            (fabSideCenterDp(1) + fabSideCenterDp(2)) / 2f,
            fabHighlightDp(1.5f),
            0.001f,
        )
        assertEquals(fabSideCenterDp(0), fabHighlightDp(-1f), 0.001f)
        assertEquals(fabSideCenterDp(3), fabHighlightDp(9f), 0.001f)
    }

    @Test
    fun highlightBlendsNeighbouringSpectrumColors() {
        val start = fabHighlightColor(SpectrumColors, 0f)
        assertEquals(SpectrumColors[0].red, start.red, 0.001f)
        assertEquals(SpectrumColors[0].blue, start.blue, 0.001f)
        val end = fabHighlightColor(SpectrumColors, 6f)
        assertEquals(SpectrumColors[6].red, end.red, 0.001f)
        val between = fabHighlightColor(SpectrumColors, 1.5f)
        val expected = lerp(SpectrumColors[1], SpectrumColors[2], 0.5f)
        assertEquals(expected.red, between.red, 0.001f)
        assertEquals(expected.green, between.green, 0.001f)
        assertEquals(expected.blue, between.blue, 0.001f)
    }
}

package me.rerere.rikkahub.ui.components.fab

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
    fun spectrumRunsFromRedToPurple() {
        val start = spectrumColor(0f)
        assertEquals(SpectrumColors[0].red, start.red, 0.001f)
        assertEquals(SpectrumColors[0].blue, start.blue, 0.001f)
        val end = spectrumColor(1f)
        assertEquals(SpectrumColors[6].red, end.red, 0.001f)
        assertEquals(SpectrumColors[6].blue, end.blue, 0.001f)
        val third = spectrumColor(1f / 3f)
        assertEquals(SpectrumColors[2].green, third.green, 0.001f)
        assertEquals(SpectrumColors[2].red, third.red, 0.001f)
    }

    @Test
    fun highlightColorStartsRedEndsPurpleAndFollowsTheSpectrum() {
        listOf(0, 1, 5, 6).forEachIndexed { tab, index ->
            assertEquals(SpectrumColors[index], fabHighlightColor(tab.toFloat()))
        }
        assertEquals(SpectrumColors[3], fabHighlightColor(1.5f))
    }
}

package me.rerere.rikkahub.ui.components.dock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FabStripGeometryTest {
    @Test
    fun pairedWingsKeepTheSamePhysicalSlotsAcrossCountChanges() {
        val slots = 0 until 4
        assertEquals(listOf(null, 0, 1, null), slots.map { fabSideIndex(it, 2) })
        assertEquals(slots.toList(), slots.map { fabSideIndex(it, 4) })
        for (slot in slots) {
            val pair = fabSideIndex(slot, 2) ?: continue
            assertEquals(
                fabSideCenterDp(slot) - fabRowWidthDp() / 2f,
                fabSideCenterDp(pair, 2) - fabRowWidthDp(2) / 2f,
                0.001f,
            )
        }
    }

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
    fun twoWingsFlankTheFabWithTheSameGapAsTheInnerHomeButtons() {
        val center = fabRowWidthDp(2) / 2f
        val left = fabSideCenterDp(0, 2)
        val right = fabSideCenterDp(1, 2)
        val innerHomeOffset = fabRowWidthDp() / 2f - fabSideCenterDp(1)
        assertEquals(SIDE_BUTTON_DP / 2f, left, 0.01f)
        assertEquals(innerHomeOffset, center - left, 0.01f)
        assertEquals(innerHomeOffset, right - center, 0.01f)
    }

    @Test
    fun twoWingHighlightSpansTheRowAndTheFullSpectrum() {
        assertEquals(fabSideCenterDp(0, 2), fabHighlightDp(-1f, 2), 0.001f)
        assertEquals(fabRowWidthDp(2) / 2f, fabHighlightDp(0.5f, 2), 0.001f)
        assertEquals(fabSideCenterDp(1, 2), fabHighlightDp(2f, 2), 0.001f)
        assertEquals(SpectrumColors.first(), fabHighlightColor(0f, 2))
        assertEquals(SpectrumColors[3], fabHighlightColor(0.5f, 2))
        assertEquals(SpectrumColors.last(), fabHighlightColor(1f, 2))
    }

    @Test
    fun centerHighlightForTwoWingsLeavesBothSideButtonsUnlit() {
        assertTrue(fabSideLit(0, 0f, 2))
        assertFalse(fabSideLit(1, 0f, 2))
        assertFalse(fabSideLit(0, 1f, 2))
        assertTrue(fabSideLit(1, 1f, 2))

        assertFalse(fabSideLit(0, 0.5f, 2))
        assertFalse(fabSideLit(1, 0.5f, 2))
        assertFalse(fabSideLit(0, 0.5f, 2, picked = 1))
        assertTrue(fabSideLit(1, 0.5f, 2, picked = 1))

        assertTrue(fabSideLit(2, 2f, 4))
        assertFalse(fabSideLit(1, 2f, 4))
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

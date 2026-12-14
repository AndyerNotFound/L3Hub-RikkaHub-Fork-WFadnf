package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionsTest {
    @Test
    fun topBarIncludesStatusInsetAndFallsBackToSafeAreaBeforeMeasurement() {
        assertEquals(96, composerHeadroomPx(88, 24, 8))
        assertEquals(32, composerHeadroomPx(0, 24, 8))
        assertEquals(56, composerHeadroomPx(40, 48, 8))
    }

    @Test
    fun collapsedLineCentersAtDifferentFontScalesAndExpandsToEightDp() {
        assertEquals(12.dp, composerVerticalPadding(24.dp, 0f))
        assertEquals(6.dp, composerVerticalPadding(36.dp, 0f))
        assertEquals(0.dp, composerVerticalPadding(52.dp, 0f))
        assertEquals(10.dp, composerVerticalPadding(24.dp, 0.5f))
        assertEquals(8.dp, composerVerticalPadding(36.dp, 1f))
    }

    @Test
    fun queueSettingControlsSendAndStopIndependentlyOfQueueCount() {
        for (count in listOf(0, 3)) {
            for (enabled in listOf(false, true)) {
                val states = listOf(false to false, false to true, true to false, true to true)
                val buttons = states.map { (running, draft) -> ComposerActions(running, draft, count, enabled) }
                assertEquals(listOf(false, true, true, true), buttons.map { it.send })
                assertEquals(listOf(false, true, false, enabled), buttons.map { it.tapSends })
                assertEquals(listOf(false, false, true, !enabled), buttons.map { it.stop })
                assertEquals(List(3) { count > 0 } + true, buttons.map { it.interject })
            }
        }
    }

    @Test
    fun queuedEditSavesInsteadOfStoppingAndEmptyEditCannotSubmit() {
        val edit = ComposerActions(true, true, 1, queueEnabled = false, editingQueue = true)
        assertEquals(true, edit.tapSends)
        assertEquals(false, edit.stop)
        assertEquals(false, edit.copy(draft = false).send)
    }
}

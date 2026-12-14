package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionsTest {
    @Test
    fun collapsedLineCentersAtDifferentFontScalesAndExpandsToEightDp() {
        assertEquals(12.dp, composerVerticalPadding(24.dp, 0f))
        assertEquals(6.dp, composerVerticalPadding(36.dp, 0f))
        assertEquals(0.dp, composerVerticalPadding(52.dp, 0f))
        assertEquals(10.dp, composerVerticalPadding(24.dp, 0.5f))
        assertEquals(8.dp, composerVerticalPadding(36.dp, 1f))
    }

    @Test
    fun runningNeverSendsOnTapEvenWhenDraftOrQueueChanges() {
        for (queued in listOf(false, true)) {
            for (draft in listOf(false, true)) {
                assertEquals(false, ComposerActions(true, draft, queued).tapSends)
                assertEquals(draft, ComposerActions(false, draft, queued).tapSends)
            }
        }
    }

    @Test
    fun queueOverridesInterjectionVisibilityWithoutChangingSend() {
        val states = listOf(
            false to false,
            false to true,
            true to false,
            true to true,
        )
        for (queued in listOf(false, true)) {
            val actions = states.map { (running, draft) -> ComposerActions(running, draft, queued) }
            assertEquals(listOf(false, true, true, true), actions.map { it.send })
            assertEquals(listOf(queued, queued, queued, true), actions.map { it.interject })
        }
    }
}

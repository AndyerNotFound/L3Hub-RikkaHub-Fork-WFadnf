package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionsTest {
    @Test
    fun heightTracksLineChangesAndShrinksAfterPaste() {
        val heights = listOf(1, 2, 3, 12, 2, 1).map { composerTextHeight(24.dp, it, 128.dp) }
        assertEquals(listOf(48.dp, 64.dp, 88.dp, 128.dp, 64.dp, 48.dp), heights)
        assertEquals(96.dp, composerTextHeight(24.dp, 5, 96.dp))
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

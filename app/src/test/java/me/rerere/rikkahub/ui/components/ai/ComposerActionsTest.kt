package me.rerere.rikkahub.ui.components.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionsTest {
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

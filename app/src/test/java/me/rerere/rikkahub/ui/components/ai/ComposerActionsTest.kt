package me.rerere.rikkahub.ui.components.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionsTest {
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

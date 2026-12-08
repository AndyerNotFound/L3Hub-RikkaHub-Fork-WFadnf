package me.rerere.rikkahub.data.ai.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class BridgeAgentSnapshotTest {
    private fun snapshot(status: String) = BridgeAgentSnapshot(
        uid = "agent",
        sessionId = Uuid.random().toString(),
        parentUid = "root",
        name = "reviewer",
        task = "task",
        model = "conversation",
        allowedTools = emptyList(),
        status = status,
    )

    @Test
    fun `only failed and canceled live children require a reroll before continuation`() {
        assertFalse(snapshot("In pending").requiresRerollForContinuation)
        assertFalse(snapshot("Completed").requiresRerollForContinuation)
        assertTrue(snapshot("Failure").requiresRerollForContinuation)
        assertTrue(snapshot("Canceled").requiresRerollForContinuation)
    }
}

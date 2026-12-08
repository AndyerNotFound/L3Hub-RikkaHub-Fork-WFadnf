package me.rerere.rikkahub.data.ai.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BridgeSubAgentArchiveTest {
    @Test
    fun `missing child in the current bridge maps to archived transcript guidance`() {
        assertEquals(
            ARCHIVED_BRIDGE_TRANSCRIPT_MESSAGE,
            archivedBridgeTranscriptMessage("sub-agent not found or not accessible to this parent agent"),
        )
        assertNull(archivedBridgeTranscriptMessage("bridge command timed out"))
        assertNull(archivedBridgeTranscriptMessage(null))
    }
}

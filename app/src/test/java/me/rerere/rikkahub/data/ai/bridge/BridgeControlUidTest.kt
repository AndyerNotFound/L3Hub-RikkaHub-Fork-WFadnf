package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeControlUidTest {
    private fun snapshot(uid: String, status: String = "In pending", rerollOf: String? = null) =
        BridgeAgentSnapshot(
            uid = uid,
            sessionId = "root",
            parentUid = "parent",
            name = "child",
            task = "task",
            model = "model",
            allowedTools = emptyList(),
            status = status,
            rerollOf = rerollOf,
        )

    @Test
    fun `a running or completed child keeps its uid`() = runTest {
        for (status in listOf("In pending", "Completed")) {
            var rerolled = 0
            val uid = resolveControlUid(
                action = "send_message",
                current = snapshot("child-1", status = status),
                delegationUid = "child-1",
                reroll = {
                    rerolled++
                    snapshot("child-2", rerollOf = "child-1")
                },
                rememberReroll = { error("must not persist without a reroll") },
            )
            assertEquals(status, "child-1", uid)
            assertEquals(status, 0, rerolled)
        }
    }

    @Test
    fun `a failed or canceled child is rerolled and the new uid is persisted`() = runTest {
        for (status in listOf("Failure", "Canceled")) {
            val persisted = mutableListOf<String>()
            val uid = resolveControlUid(
                action = "send_message",
                current = snapshot("child-1", status = status),
                delegationUid = "child-1",
                reroll = { snapshot("child-2", rerollOf = "child-1") },
                rememberReroll = { persisted += it.uid },
            )
            assertEquals(status, "child-2", uid)
            assertEquals(status, listOf("child-2"), persisted)
        }
    }

    @Test
    fun `cancel never rerolls even when the child failed`() = runTest {
        val uid = resolveControlUid(
            action = "cancel",
            current = snapshot("child-1", status = "Failure"),
            delegationUid = "child-1",
            reroll = { error("a cancel must not start a new generation") },
            rememberReroll = { error("a cancel must not persist a reroll") },
        )

        assertEquals("child-1", uid)
    }

    @Test
    fun `a reroll that answers with an old identity is rejected`() = runTest {
        var persisted = false
        val failure = runCatching {
            resolveControlUid(
                action = "send_message",
                current = snapshot("child-1", status = "Failure"),
                delegationUid = "child-1",
                reroll = { snapshot("child-9", rerollOf = "someone-else") },
                rememberReroll = { persisted = true },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(false, persisted)
    }
}

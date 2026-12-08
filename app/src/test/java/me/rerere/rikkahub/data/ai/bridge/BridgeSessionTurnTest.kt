package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Turn correlation over a scripted peer.
 *
 * `turn_end` carries no request id, so the only thing keeping two turns apart is the
 * 1-based `turn_id`. That rule is invisible in a green end-to-end run and expensive when
 * it breaks: a host that drifts one id ahead waits forever on a frame that never comes.
 */
class BridgeSessionTurnTest {
    private suspend fun openSession(
        transport: ScriptedBridgeTransport,
        scope: CoroutineScope,
    ): BridgeSession {
        val bridge = BridgeSession(
            transport,
            scope,
            onRequest = { error("this test never asks the host") },
            onEvent = {},
            onClosed = {},
        )
        val opening = scope.async {
            bridge.open(buildJsonObject { put("type", "open") }, emptySet())
        }
        transport.ready()
        withTimeout(5_000) { opening.await() }
        return bridge
    }

    @Test(timeout = 20_000)
    fun `turns are matched by the bridge turn id`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bridge = openSession(transport, scope)
        try {
            val first = async { bridge.run("one") }
            withTimeout(5_000) { awaitRuns(transport, 1) }
            transport.turnEnd(1, "first")
            assertEquals("first", withTimeout(5_000) { first.await() }.output)

            val second = async { bridge.run("two") }
            withTimeout(5_000) { awaitRuns(transport, 2) }
            transport.turnEnd(2, "second")
            assertEquals("second", withTimeout(5_000) { second.await() }.output)
        } finally {
            bridge.close()
        }
    }

    @Test(timeout = 20_000)
    fun `a late turn_end for an earlier turn never settles the current one`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bridge = openSession(transport, scope)
        try {
            val first = async { bridge.run("one") }
            withTimeout(5_000) { awaitRuns(transport, 1) }
            transport.turnEnd(1, "first")
            withTimeout(5_000) { first.await() }

            val second = async { bridge.run("two") }
            withTimeout(5_000) { awaitRuns(transport, 2) }
            // A duplicate of turn 1's terminal frame must be dropped, not read as turn 2.
            transport.turnEnd(1, "stale")
            delay(200)
            assertTrue("the stale frame must not settle turn 2", second.isActive)

            transport.turnEnd(2, "second")
            assertEquals("second", withTimeout(5_000) { second.await() }.output)
        } finally {
            bridge.close()
        }
    }

    @Test(timeout = 20_000)
    fun `a run that never reaches the bridge does not consume a turn id`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bridge = openSession(transport, scope)
        try {
            transport.failNextRunWrite = true
            val failed = async { runCatching { bridge.run("lost") } }
            assertNotNull(withTimeout(5_000) { failed.await() }.exceptionOrNull())

            // The bridge never saw a turn, so the next run is still turn 1.
            val retried = async { bridge.run("recovered") }
            withTimeout(5_000) { awaitRuns(transport, 2) }
            transport.turnEnd(1, "recovered")
            assertEquals("recovered", withTimeout(5_000) { retried.await() }.output)
        } finally {
            bridge.close()
        }
    }

    @Test(timeout = 20_000)
    fun `control frames carry no request id`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bridge = openSession(transport, scope)
        try {
            val run = async { bridge.run("hello") }
            withTimeout(5_000) { awaitRuns(transport, 1) }
            transport.turnEnd(1)
            withTimeout(5_000) { run.await() }

            bridge.abort()
            bridge.shutdown()

            val runFrame = transport.framesOf("run").single()
            assertEquals("hello", runFrame["input"]?.jsonPrimitive?.content)
            assertFalse("request_id" in runFrame)
            listOf("abort", "shutdown").forEach { type ->
                val frame = transport.framesOf(type).single()
                assertEquals("a $type frame carries only its type", setOf("type"), frame.keys)
                assertNull(frame["request_id"])
            }
        } finally {
            bridge.close()
        }
    }

    @Test(timeout = 20_000)
    fun `an unexpected tool set from the bridge is refused before the first turn`() =
        runBlocking {
            val transport = ScriptedBridgeTransport(tools = listOf("unexpected"))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val bridge = BridgeSession(
                transport,
                scope,
                onRequest = { error("this test never asks the host") },
                onEvent = {},
                onClosed = {},
            )
            val opening = async {
                runCatching { bridge.open(buildJsonObject { put("type", "open") }, emptySet()) }
            }
            transport.ready()
            val failure = withTimeout(5_000) { opening.await() }.exceptionOrNull()
            assertNotNull("a bridge that registers another tool set must fail the open", failure)
            bridge.close()
        }

    private suspend fun awaitRuns(transport: ScriptedBridgeTransport, count: Int) {
        while (transport.runAttempts < count) delay(10)
    }
}

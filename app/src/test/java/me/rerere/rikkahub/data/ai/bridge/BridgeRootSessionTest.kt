package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** The root open frame and the root turn path, asserted on what crosses the pipe. */
class BridgeRootSessionTest {
    private val conversationId: Uuid = Uuid.random()

    private fun tool(name: String, readOnly: Boolean) = BridgeToolSpec(
        name = name,
        description = "a host tool",
        parameters = buildJsonObject { put("type", "object") },
        requiresApproval = false,
        readOnly = readOnly,
    )

    private suspend fun open(
        transport: ScriptedBridgeTransport,
        scope: CoroutineScope,
        tools: List<BridgeToolSpec> = emptyList(),
    ): BridgeRootSession {
        val root = BridgeRootSession(
            conversationId = conversationId,
            scope = scope,
            onModel = { error("this test answers no model request") },
        )
        val opening = scope.async { root.open(transport, tools) }
        transport.ready()
        withTimeout(5_000) { opening.await() }
        return root
    }

    @Test(timeout = 20_000)
    fun `the root open frame carries the limits that matter and no system prompt`() = runBlocking {
        val transport = ScriptedBridgeTransport(tools = listOf("search_web"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val root = open(transport, scope, listOf(tool("search_web", readOnly = true)))
        try {
            val open = transport.framesOf("open").single()
            // The host already prepends a system prompt when it builds a step; sending one
            // here would leave the model with two.
            assertFalse("the root open frame must not send a system prompt", "system_prompt" in open)
            assertEquals(conversationId.toString(), open["session_id"]?.jsonPrimitive?.content)

            val limits = open.getValue("limits").jsonObject
            // No in-process hierarchy: dispatch stays a host tool under this snapshot.
            assertEquals("false", limits["enable_subagents"]?.jsonPrimitive?.content)
            assertEquals("true", limits["host_subagents_only"]?.jsonPrimitive?.content)
            assertEquals(ROOT_MAX_STEPS.toString(), limits["max_steps"]?.jsonPrimitive?.content)
            assertEquals(
                ROOT_TOOL_PARALLELISM.toString(),
                limits["max_tool_parallelism"]?.jsonPrimitive?.content,
            )
            assertEquals(
                ROOT_TOOL_TIMEOUT_MILLIS.toString(),
                limits["tool_timeout_millis"]?.jsonPrimitive?.content,
            )
            // The vendored runtime predates TRANS/02 and its `LoopLimits` is
            // `deny_unknown_fields`: an extra key here would get the whole open frame
            // refused. Batch 2 adds the field, and the vendor bump adds the key.
            assertFalse("respect_read_only" in limits)
        } finally {
            root.close()
        }
    }

    @Test(timeout = 20_000)
    fun `a root turn returns its terminal frame`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val root = open(transport, scope)
        try {
            val turn = async { root.run("hello") }
            withTimeout(5_000) { awaitRuns(transport, 1) }
            transport.turnEnd(1, "hi there")
            val end = withTimeout(5_000) { turn.await() }
            assertEquals("completed", end.status)
            assertEquals("hi there", end.output)
        } finally {
            root.close()
        }
    }

    @Test(timeout = 20_000)
    fun `a tool request the root cannot honour becomes a readable tool error`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // The default handler is the interesting case: a root session wires no tools yet.
        val root = BridgeRootSession(
            conversationId = conversationId,
            scope = scope,
            onModel = { error("this test answers no model request") },
        )
        val opening = scope.async { root.open(transport) }
        transport.ready()
        withTimeout(5_000) { opening.await() }
        try {
            transport.deliver(buildJsonObject {
                put("type", "tool_request")
                put("id", "tool-1")
                put("call_id", "call-1")
                put("name", "search_web")
                put("arguments", buildJsonObject { })
            })
            val reply = withTimeout(5_000) { awaitFrame(transport, "tool_reply") }
            assertEquals("tool-1", reply["id"]?.jsonPrimitive?.content)
            assertEquals("true", reply["error"]?.jsonPrimitive?.content)
            // A refusal the model can read and correct; silence would stall the turn.
            assertTrue(reply.getValue("content").jsonPrimitive.content.isNotBlank())
        } finally {
            root.close()
        }
    }

    @Test(timeout = 20_000)
    fun `an approval request is denied when no handler is wired`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val root = open(transport, scope)
        try {
            transport.deliver(buildJsonObject {
                put("type", "approval_request")
                put("id", "approval-1")
                put("tool_name", "phone_use")
                put("arguments", buildJsonObject { })
                put("depth", 0)
            })
            val reply = withTimeout(5_000) { awaitFrame(transport, "approval_reply") }
            assertEquals("approval-1", reply["id"]?.jsonPrimitive?.content)
            assertEquals("false", reply["approved"]?.jsonPrimitive?.content)
            assertNull(reply["answer"])
        } finally {
            root.close()
        }
    }

    @Test(timeout = 20_000)
    fun `a closed root session refuses a second open and stops writing`() = runBlocking {
        val transport = ScriptedBridgeTransport()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val root = open(transport, scope)
        root.close()

        assertTrue("close must reach the transport", transport.closed)
        val reopened = runCatching {
            root.open(ScriptedBridgeTransport())
        }.exceptionOrNull()
        assertTrue(
            "a closed session must not open again",
            reopened is IllegalStateException || reopened is IllegalArgumentException,
        )
    }

    private suspend fun awaitRuns(transport: ScriptedBridgeTransport, count: Int) {
        while (transport.runAttempts < count) delay(10)
    }

    private suspend fun awaitFrame(transport: ScriptedBridgeTransport, type: String): JsonObject {
        while (true) {
            transport.framesOf(type).singleOrNull()?.let { return it }
            delay(10)
        }
    }
}

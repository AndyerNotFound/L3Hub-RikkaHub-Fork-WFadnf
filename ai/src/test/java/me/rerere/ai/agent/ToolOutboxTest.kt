package me.rerere.ai.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolOutboxTest {
    /** 等到条件成立，避免依赖某一次 yield 的调度时机 */
    private suspend fun awaitUntil(condition: () -> Boolean) {
        repeat(1_000) {
            if (condition()) return
            yield()
        }
        throw AssertionError("condition was never met")
    }

    @Test
    fun `read only calls run together up to the limit`() = runTest {
        val outbox = ToolOutbox(maxParallel = { 3 })
        val release = CompletableDeferred<Unit>()

        coroutineScope {
            val jobs = (1..3).map {
                launch { outbox.run(readOnly = true) { release.await() } }
            }
            awaitUntil { outbox.runningCount == 3 }

            val fourth = async { outbox.run(readOnly = true) { "fourth" } }
            awaitUntil { outbox.queuedCount == 1 }
            assertFalse(fourth.isCompleted)

            release.complete(Unit)
            assertEquals("fourth", fourth.await())
            jobs.forEach { it.join() }
        }
        assertEquals(0, outbox.runningCount)
        assertEquals(0, outbox.queuedCount)
    }

    @Test
    fun `calls start in submission order`() = runTest {
        val outbox = ToolOutbox(maxParallel = { 1 })
        val order = mutableListOf<Int>()
        // 先同步提交，确保进入队列的顺序就是 1..5
        val tickets = (1..5).map { outbox.submit(readOnly = true) }

        coroutineScope {
            tickets.mapIndexed { index, ticket ->
                async {
                    ticket.awaitStart()
                    try {
                        synchronized(order) { order += index + 1 }
                    } finally {
                        ticket.finish()
                    }
                }
            }.awaitAll()
        }

        assertEquals(listOf(1, 2, 3, 4, 5), order)
    }

    @Test
    fun `a write never overlaps a running call`() = runTest {
        val outbox = ToolOutbox(maxParallel = { 4 })
        val release = CompletableDeferred<Unit>()
        var writeStarted = false
        var overlapped = false

        coroutineScope {
            val read = launch { outbox.run(readOnly = true) { release.await() } }
            awaitUntil { outbox.runningCount == 1 }

            val write = launch {
                outbox.run(readOnly = false) {
                    writeStarted = true
                    // 写操作开始时，前面那个只读调用必须已经结束
                    if (outbox.runningCount != 1) overlapped = true
                }
            }
            yield()
            assertFalse(writeStarted)

            release.complete(Unit)
            read.join()
            write.join()
        }

        assertTrue(writeStarted)
        assertFalse(overlapped)
    }

    @Test
    fun `cancelling a queued call frees its place in line`() = runTest {
        val outbox = ToolOutbox(maxParallel = { 1 })
        val release = CompletableDeferred<Unit>()

        coroutineScope {
            val holder = launch { outbox.run(readOnly = true) { release.await() } }
            awaitUntil { outbox.runningCount == 1 }

            val queued = launch { outbox.run(readOnly = true) { "never" } }
            awaitUntil { outbox.queuedCount == 1 }
            queued.cancel()

            val after = async { outbox.run(readOnly = true) { "after" } }
            yield()
            // 名额还被 holder 占着，取消只让后面的调用前移，不能让它提前开始
            assertFalse(after.isCompleted)

            release.complete(Unit)
            holder.join()
            assertEquals("after", after.await())
        }
        assertEquals(0, outbox.queuedCount)
    }

    @Test
    fun `lowering the limit takes effect for the next admission`() = runTest {
        var limit = 2
        val outbox = ToolOutbox(maxParallel = { limit })
        val release = CompletableDeferred<Unit>()

        coroutineScope {
            val first = launch { outbox.run(readOnly = true) { release.await() } }
            awaitUntil { outbox.runningCount == 1 }
            limit = 1

            val second = async { outbox.run(readOnly = true) { "second" } }
            awaitUntil { outbox.queuedCount == 1 }
            assertFalse(second.isCompleted)

            release.complete(Unit)
            first.join()
            assertEquals("second", second.await())
        }
    }

    @Test
    fun `step gate never exceeds its permits`() = runTest {
        val gate = StepGate(maxPermits = { 2 })
        val release = CompletableDeferred<Unit>()
        var peak = 0

        coroutineScope {
            val jobs = (1..4).map {
                launch {
                    gate.withPermit {
                        synchronized(gate) { peak = maxOf(peak, gate.activeCount) }
                        release.await()
                    }
                }
            }
            awaitUntil { gate.activeCount == 2 && gate.queuedCount == 2 }
            assertEquals(2, gate.activeCount)

            release.complete(Unit)
            jobs.forEach { it.join() }
        }

        assertEquals(2, peak)
        assertEquals(0, gate.activeCount)
    }
}

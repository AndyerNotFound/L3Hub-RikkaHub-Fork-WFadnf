package me.rerere.rikkahub.ui.components.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class ExitRequestTest {
    @Test
    fun repeatedSelectionsShareExitAndUseLastDestination() = runTest {
        val request = ExitRequest(this)
        val closed = CompletableDeferred<Boolean>()
        val visits = mutableListOf<Int>()
        request.submit({ closed.await() }) { visits.add(1) }
        yield()
        request.submit({ error("restarted exit") }) { visits.add(2) }
        assertEquals(emptyList<Int>(), visits)
        closed.complete(true)
        yield()
        assertEquals(listOf(2), visits)
    }

    @Test
    fun cancelledExitCannotClearItsReplacement() = runTest {
        val request = ExitRequest(this)
        val closed = CompletableDeferred<Boolean>()
        val visits = mutableListOf<Int>()
        request.submit({ closed.await() }) { visits.add(1) }
        yield()
        request.cancel()
        request.submit({ true }) { visits.add(2) }
        closed.complete(true)
        yield()
        assertEquals(listOf(2), visits)
    }

    @Test
    fun reversedExitDoesNotNavigate() = runTest {
        val request = ExitRequest(this)
        request.submit({ false }) { error("navigated while open") }
        yield()
    }
}

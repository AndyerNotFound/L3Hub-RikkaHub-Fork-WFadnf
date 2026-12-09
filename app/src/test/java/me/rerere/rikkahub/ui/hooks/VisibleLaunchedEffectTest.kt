package me.rerere.rikkahub.ui.hooks

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VisibleLaunchedEffectTest {
    private val dispatcher = StandardTestDispatcher()

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Before
    fun setMain() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun resetMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a retained hidden panel does not start its polling job`() = runTest {
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.STARTED
        val visible = MutableStateFlow(false)
        var starts = 0
        var stops = 0
        backgroundScope.launch {
            owner.lifecycle.repeatWhenVisible(visible) {
                starts++
                try {
                    awaitCancellation()
                } finally {
                    stops++
                }
            }
        }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, starts)

        visible.value = true
        runCurrent()
        assertEquals(1, starts)
        visible.value = false
        runCurrent()
        assertEquals(1, stops)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, starts)

        visible.value = true
        runCurrent()
        assertEquals(2, starts)
    }

    @Test
    fun `backgrounding cancels polling and foregrounding refreshes immediately`() = runTest {
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.CREATED
        var polls = 0
        val job = backgroundScope.launch {
            owner.lifecycle.repeatWhenVisible(MutableStateFlow(true)) {
                while (true) {
                    polls++
                    delay(1_000)
                }
            }
        }
        runCurrent()
        assertEquals(0, polls)
        owner.registry.currentState = Lifecycle.State.STARTED
        runCurrent()
        assertEquals(1, polls)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2, polls)

        owner.registry.currentState = Lifecycle.State.CREATED
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(2, polls)

        owner.registry.currentState = Lifecycle.State.STARTED
        runCurrent()
        assertEquals(3, polls)
        owner.registry.currentState = Lifecycle.State.DESTROYED
        runCurrent()
        assertTrue(job.isCompleted)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(3, polls)
    }

    @Test
    fun `a finite refresh restarts on reopen without idle timers`() = runTest {
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.STARTED
        val visible = MutableStateFlow(true)
        var refreshes = 0
        backgroundScope.launch {
            owner.lifecycle.repeatWhenVisible(visible) { refreshes++ }
        }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, refreshes)
        visible.value = false
        runCurrent()
        visible.value = true
        runCurrent()
        assertEquals(2, refreshes)
        owner.registry.currentState = Lifecycle.State.CREATED
        runCurrent()
        owner.registry.currentState = Lifecycle.State.STARTED
        runCurrent()
        assertEquals(3, refreshes)
    }

    @Test
    fun `repeated visibility and lifecycle events never overlap pollers`() = runTest {
        val owner = Owner()
        owner.registry.currentState = Lifecycle.State.STARTED
        val visible = MutableStateFlow(true)
        var active = 0
        var peak = 0
        backgroundScope.launch {
            owner.lifecycle.repeatWhenVisible(visible) {
                active++
                peak = maxOf(peak, active)
                try {
                    awaitCancellation()
                } finally {
                    active--
                }
            }
        }
        runCurrent()
        repeat(4) {
            visible.value = false
            runCurrent()
            assertEquals(0, active)
            visible.value = true
            runCurrent()
            owner.registry.currentState = Lifecycle.State.CREATED
            runCurrent()
            assertEquals(0, active)
            owner.registry.currentState = Lifecycle.State.RESUMED
            runCurrent()
            assertEquals(1, active)
        }
        assertEquals(1, peak)
        owner.registry.currentState = Lifecycle.State.DESTROYED
        runCurrent()
        assertEquals(0, active)
    }
}

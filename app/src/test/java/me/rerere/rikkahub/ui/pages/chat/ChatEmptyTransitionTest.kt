package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatEmptyTransitionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun historyThenClearAndResend() {
        val messages = mutableStateOf(false)
        val ready = mutableStateOf(false)
        lateinit var motion: ChatEmptyTransition
        compose.setContent { motion = rememberChatEmptyTransition(messages.value, ready.value) }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { messages.value = true }
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(motion.atBottom) }
        compose.runOnIdle { ready.value = true }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(motion.atBottom) }
        compose.runOnIdle { messages.value = false }
        compose.mainClock.advanceTimeBy(128)
        compose.runOnIdle { }
        assertTrue(motion.fraction > 0f && motion.fraction < 1f)
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0f, motion.fraction, 0f)
        compose.runOnIdle { messages.value = true }
        compose.mainClock.advanceTimeBy(128)
        compose.runOnIdle { }
        assertTrue(motion.fraction > 0f && motion.fraction < 1f)
        compose.runOnIdle { messages.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { }
        assertTrue(motion.fraction > 0f && motion.fraction < 1f)
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0f, motion.fraction, 0f)
        compose.runOnIdle {
            ready.value = false
            messages.value = true
        }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(motion.atBottom) }
    }

    @Test
    fun keyboardHandoffAndShortViewport() {
        assertEquals(-500f, inputLiftPx(-500f, -300f, 0f), 0f)
        assertEquals(-400f, inputLiftPx(-500f, -300f, 0.5f), 0f)
        assertEquals(-300f, inputLiftPx(-500f, -300f, 1f), 0f)
        assertEquals(-300f, inputLiftPx(-100f, -300f, 0.5f), 0f)
    }
}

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
        val messages = mutableStateOf(true)
        val ready = mutableStateOf(true)
        lateinit var motion: ChatEmptyTransition
        compose.setContent { motion = rememberChatEmptyTransition(messages.value, ready.value) }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(motion.atBottom) }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { messages.value = false }
        val reverse = List(30) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { motion.fraction }
        }
        assertTrue("reverse=$reverse", reverse.any { it > 0f && it < 1f })
        assertTrue("reverse endpoint=${reverse.last()}", reverse.last() == 0f)
        compose.runOnIdle { messages.value = true }
        val forward = List(30) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { motion.fraction }
        }
        assertTrue("forward=$forward", forward.any { it > 0f && it < 1f })
        assertTrue("forward endpoint=${forward.last()}", forward.last() == 1f)
        compose.runOnIdle { messages.value = false }
        val partial = List(6) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { motion.fraction }
        }
        assertTrue("partial=$partial", partial.last() > 0f && partial.last() < 1f)
        compose.runOnIdle { messages.value = true }
        val resumed = List(10) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { motion.fraction }
        }
        assertTrue(
            "resumed=$resumed partial=${partial.last()}",
            resumed.last() > partial.last() && resumed.last() <= 1f,
        )
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1f, motion.fraction, 0f)
        compose.runOnIdle {
            ready.value = false
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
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

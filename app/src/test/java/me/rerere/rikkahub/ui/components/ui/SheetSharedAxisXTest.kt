package me.rerere.rikkahub.ui.components.ui

import android.app.Application
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.AnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalAnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class SheetSharedAxisXTest {
    @get:Rule
    val compose = createComposeRule()

    private val page = mutableIntStateOf(0)
    private val revision = mutableIntStateOf(0)
    private val animations = mutableStateOf(true)
    private val mounts = mutableMapOf<Int, Int>()

    @Test
    fun `forward and backward share a short X axis without moving the viewport or navigation`() {
        host()
        val viewport = bounds("viewport")
        val navigation = bounds("navigation")
        val origin = left(0)
        compose.mainClock.autoAdvance = false

        moveTo(1)
        val outgoing = left(0)
        val incoming = left(1)
        assertTrue("Outgoing must move left: origin=$origin, actual=$outgoing", outgoing < origin)
        assertTrue(outgoing >= origin - 30f)
        assertTrue("Incoming must enter from right: origin=$origin, actual=$incoming", incoming > origin)
        assertTrue(incoming <= origin + 30f)
        assertEquals(viewport, bounds("viewport"))
        assertEquals(navigation, bounds("navigation"))
        settle()
        compose.onNodeWithTag("page0").assertDoesNotExist()
        assertEquals(origin, left(1), 0.5f)

        moveTo(0)
        assertTrue(left(1) > origin)
        assertTrue(left(0) < origin)
        assertEquals(viewport, bounds("viewport"))
        assertEquals(navigation, bounds("navigation"))
        settle()
        compose.onNodeWithTag("page1").assertDoesNotExist()
        assertEquals(origin, left(0), 0.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `RTL mirrors forward and backward motion`() {
        host(direction = LayoutDirection.Rtl)
        val origin = left(0)
        compose.mainClock.autoAdvance = false
        moveTo(1)
        val outgoing = left(0)
        val incoming = left(1)
        assertTrue("RTL outgoing must move right: origin=$origin, actual=$outgoing", outgoing > origin)
        assertTrue("RTL incoming must enter from left: origin=$origin, actual=$incoming", incoming < origin)
        settle()
        moveTo(0)
        assertTrue(left(1) < origin)
        assertTrue(left(0) > origin)
        settle()
        assertEquals(origin, left(0), 0.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `reversing and advancing an unfinished transition ends on only the requested page`() {
        host()
        compose.mainClock.autoAdvance = false
        moveTo(1)
        moveTo(0)
        moveTo(2)
        settle()
        compose.onNodeWithTag("page0").assertDoesNotExist()
        compose.onNodeWithTag("page1").assertDoesNotExist()
        compose.onNodeWithTag("page2").assertExists()
        assertEquals(bounds("viewport").left.value, left(2), 0.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `editing an answer on the same page does not remount content or start a transition`() {
        host()
        val original = bounds("page0")
        compose.runOnIdle { revision.intValue++ }
        assertEquals(original, bounds("page0"))
        assertEquals(1, mounts[0])
    }

    @Test
    fun `disabled animations replace content without a delayed fade or slide`() {
        animations.value = false
        host()
        val origin = left(0)
        compose.mainClock.autoAdvance = false
        moveTo(1)
        compose.onNodeWithTag("page0").assertDoesNotExist()
        assertEquals(origin, left(1), 0.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `fast speed completes within its configured duration`() {
        host(speed = AnimationSpeed.FAST)
        compose.mainClock.autoAdvance = false
        moveTo(1)
        advanceFrames(15)
        compose.onNodeWithTag("page0").assertDoesNotExist()
        assertEquals(bounds("viewport").left.value, left(1), 0.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `gentle speed does not prematurely dispose the outgoing page`() {
        host(speed = AnimationSpeed.GENTLE)
        compose.mainClock.autoAdvance = false
        moveTo(1)
        advanceFrames(15)
        compose.onNodeWithTag("page0").assertExists()
        settle()
        compose.onNodeWithTag("page0").assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `fade through never makes incoming and outgoing text visible together`() {
        val materialEasing = sharedAxisXEasing(RuntimeEnvironment.getApplication())
        for (easing in listOf(LinearEasing, materialEasing)) {
            val enter = sharedAxisXEnterEasing(easing)
            val exit = sharedAxisXExitEasing(easing)
            var lastIncoming = 0f
            var lastOutgoing = 1f
            for (sample in 0..1000) {
                val fraction = sample / 1000f
                val incoming = enter.transform(fraction)
                val outgoing = 1f - exit.transform(fraction)
                assertTrue(incoming in 0f..1f && outgoing in 0f..1f)
                assertTrue(incoming >= lastIncoming && outgoing <= lastOutgoing)
                assertTrue("Overlapping text at $fraction", incoming == 0f || outgoing == 0f)
                lastIncoming = incoming
                lastOutgoing = outgoing
            }
            assertEquals(0f, enter.transform(0f), 0f)
            assertEquals(1f, enter.transform(1f), 0f)
            assertEquals(0f, exit.transform(0f), 0f)
            assertEquals(1f, exit.transform(1f), 0f)
        }
        assertEquals(0f, sharedAxisXEnterEasing(LinearEasing).transform(0.35f), 0f)
        assertEquals(1f, sharedAxisXExitEasing(LinearEasing).transform(0.35f), 0f)
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun left(index: Int) = bounds("page$index").left.value

    private fun moveTo(index: Int) {
        compose.runOnIdle { page.intValue = index }
        // AnimatedContent's deferred slide starts after composition and measurement.
        // Sample a non-zero IntOffset while still before even the fastest 180ms exit.
        advanceFrames(6)
    }

    // Android's draw/layout work is not driven solely by MainTestClock. Flush it
    // after each frame so AnimatedContent can measure and start its child animations.
    // autoAdvance stays false: waiting here must not finish an animation for us.
    private fun advanceFrames(count: Int) {
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    private fun settle() = advanceFrames(63)

    private fun host(
        direction: LayoutDirection = LayoutDirection.Ltr,
        speed: AnimationSpeed = AnimationSpeed.SYSTEM,
    ) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides direction,
                    LocalAnimationSpeed provides speed,
                    LocalAnimationsEnabled provides animations.value,
                ) {
                    Column(Modifier.size(320.dp, 360.dp)) {
                        SheetSharedAxisX(
                            page = page.intValue,
                            indexOf = { it },
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("viewport"),
                        ) { index ->
                            DisposableEffect(index) {
                                mounts[index] = mounts.getOrDefault(index, 0) + 1
                                onDispose { }
                            }
                            Box(Modifier.fillMaxSize().testTag("page$index")) {
                                Text("Question $index: ${revision.intValue}")
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(48.dp).testTag("navigation"))
                    }
                }
            }
        }
    }
}

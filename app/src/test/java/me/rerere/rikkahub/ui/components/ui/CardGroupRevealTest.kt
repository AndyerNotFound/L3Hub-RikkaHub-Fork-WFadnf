package me.rerere.rikkahub.ui.components.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.AnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalSettingsCards
import me.rerere.rikkahub.ui.theme.motionSchemeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Sample every frame: snap-only tests miss spatial spring zero crossings and remounts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class CardGroupRevealTest {
    @get:Rule
    val compose = createComposeRule()

    private val visible = mutableStateOf(false)
    private var tailMounts = 0
    private var tailDisposals = 0
    private var dependentMounts = 0
    private var dependentDisposals = 0

    @Test
    fun `expressive card reveal never flashes back after reaching zero`() {
        revealCycle(MotionScheme.expressive())
    }

    @Test
    fun `fast card reveal has monotonic bounds`() {
        revealCycle(motionSchemeOf(AnimationSpeed.FAST))
    }

    @Test
    fun `gentle card reveal has monotonic bounds`() {
        revealCycle(motionSchemeOf(AnimationSpeed.GENTLE))
    }

    @Test
    fun `list layout also keeps later row state while dependent rows change`() {
        revealCycle(MotionScheme.expressive(), cards = false)
    }

    @Test
    fun `disabled motion changes height immediately without remounting later rows`() {
        host(SnapTestMotionScheme)
        val collapsed = height()
        compose.runOnIdle { visible.value = true }
        assertTrue(height() > collapsed)
        compose.runOnIdle { visible.value = false }
        assertEquals(collapsed, height())
        assertTailStable()
    }

    @Test
    fun `reversing an unfinished reveal keeps existing controls mounted`() {
        host(MotionScheme.expressive())
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { visible.value = true }
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        val partial = height()
        compose.runOnIdle { visible.value = false }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.runOnIdle { visible.value = true }
        repeat(90) { compose.mainClock.advanceTimeByFrame() }
        assertTrue(height() >= partial)
        assertTailStable()
        compose.runOnIdle { visible.value = false }
        repeat(90) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(dependentMounts, dependentDisposals)
        assertTailStable()
        compose.mainClock.autoAdvance = true
    }

    private fun revealCycle(scheme: MotionScheme, cards: Boolean = true) {
        host(scheme, cards)
        val collapsed = height()
        assertTailStable()
        compose.mainClock.autoAdvance = false
        repeat(2) {
            compose.runOnIdle { visible.value = true }
            assertMonotonicHeight(expanding = true)
            val expanded = height()
            assertTrue(expanded > collapsed)
            assertTailStable()
            assertEquals("Two dependent controls mount exactly once per reveal", (it + 1) * 2, dependentMounts)
            compose.runOnIdle { visible.value = false }
            assertMonotonicHeight(expanding = false)
            assertEquals(collapsed, height())
            assertEquals("Hidden controls must not reappear as the spring settles", dependentMounts, dependentDisposals)
            assertTailStable()
        }
        compose.mainClock.autoAdvance = true
    }

    private fun assertMonotonicHeight(expanding: Boolean) {
        var previous = height()
        repeat(90) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val next = height()
            assertTrue(
                "Reveal reversed at frame $frame: $previous -> $next",
                if (expanding) next >= previous else next <= previous,
            )
            previous = next
        }
    }

    private fun height() = compose.onNodeWithTag("group").fetchSemanticsNode().size.height

    private fun assertTailStable() {
        assertEquals("Later row must not remount when its visible index changes", 1, tailMounts)
        assertEquals(0, tailDisposals)
    }

    private fun host(scheme: MotionScheme, cards: Boolean = true) {
        compose.setContent {
            MaterialTheme(motionScheme = scheme) {
                CompositionLocalProvider(LocalSettingsCards provides cards) {
                    Column(Modifier.width(360.dp).height(700.dp).verticalScroll(rememberScrollState())) {
                        CardGroup(Modifier.testTag("group")) {
                            switchItem(
                                checked = visible.value,
                                onCheckedChange = { visible.value = it },
                                headlineContent = { Text("Show dependent options") },
                            )
                            animatedItem(
                                visible = { visible.value },
                                headlineContent = {
                                    DisposableEffect(Unit) {
                                        dependentMounts++
                                        onDispose { dependentDisposals++ }
                                    }
                                    Text("Dependent option")
                                },
                            )
                            animatedFormItem(visible = { visible.value }) {
                                DisposableEffect(Unit) {
                                    dependentMounts++
                                    onDispose { dependentDisposals++ }
                                }
                                Box(Modifier.height(240.dp))
                            }
                            formItem {
                                DisposableEffect(Unit) {
                                    tailMounts++
                                    onDispose { tailDisposals++ }
                                }
                                Text("Stable editor below dependent options")
                            }
                        }
                    }
                }
            }
        }
    }
}

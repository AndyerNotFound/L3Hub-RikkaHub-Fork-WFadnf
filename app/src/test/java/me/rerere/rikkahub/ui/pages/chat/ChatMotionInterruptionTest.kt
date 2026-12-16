package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.fetchSemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.modifier.motionStretchHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class ChatMotionInterruptionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun cancelledSwipePastHalfwayDoesNotNavigate() {
        val progress = Animatable(0f)
        var commits = 0
        compose.setContent {
            Box(
                Modifier.size(300.dp).testTag("page").previewSwipeGesture(
                    progress = progress,
                    scope = rememberCoroutineScope(),
                    layoutDirection = LayoutDirection.Ltr,
                    view = ChatPageView.Messages,
                    canEnterPreview = { true },
                    isPreviewMode = { false },
                    onPreviewModeChange = { commits++ },
                ),
            )
        }
        val page = compose.onNodeWithTag("page")
        page.performTouchInput {
            down(Offset(280f, 100f))
            moveTo(Offset(220f, 100f))
            moveTo(Offset(30f, 100f))
        }
        compose.runOnIdle { assertTrue(progress.value > 0.5f) }
        page.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(0, commits)
            assertEquals(0f, progress.value, 0.001f)
        }
    }

    @Test
    fun shrinkAfterStreamingGrowthNeverReportsStaleHeight() {
        val height = mutableStateOf(40.dp)
        fun px(dp: Int): Int = with(compose.density) { dp.dp.roundToPx() }
        val start = px(40)
        val grown = px(200)
        val shrunk = px(80)
        val regrown = px(230)
        compose.setContent {
            Box(Modifier.testTag("stretch").motionStretchHeight(animationSpec = tween(300))) {
                Spacer(Modifier.fillMaxWidth().height(height.value))
            }
        }
        fun measured(): Int = compose.onNodeWithTag("stretch").fetchSemanticsNode().size.height
        assertEquals(start, measured())
        compose.runOnIdle { height.value = 200.dp }
        compose.waitForIdle()
        assertEquals(grown, measured())

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { height.value = 80.dp }
        compose.mainClock.advanceTimeByFrame()
        val during = List(6) {
            compose.mainClock.advanceTimeByFrame()
            measured()
        }
        assertTrue(during.isNotEmpty() && during.all { it in shrunk..grown })
        assertTrue(during.any { it in (shrunk + 1) until grown })
        repeat(24) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(shrunk, measured())

        compose.runOnIdle { height.value = 230.dp }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(regrown, measured())
        compose.mainClock.autoAdvance = true
    }
}

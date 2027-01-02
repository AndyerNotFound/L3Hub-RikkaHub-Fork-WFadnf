package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.replyContentSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class ChatStreamingFollowTest {
    @get:Rule val compose = createComposeRule()

    private val list = LazyListState()
    private val anchor = ChatScrollAnchorState(followReply = true)
    private val follow = ChatFollowLock(true)
    private val height = mutableStateOf(320.dp)
    private val replyId = Uuid.random()

    private fun mount(animated: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalAnimationsEnabled provides animated) {
                LookaheadScope {
                    FollowStreamingReply(list, anchor, follow)
                    LazyColumn(
                        state = list,
                        modifier = Modifier.size(240.dp).testTag("list"),
                        contentPadding = PaddingValues(top = 20.dp, bottom = 40.dp),
                    ) {
                        item(key = "reply", contentType = "reply") {
                            MessageEnterSlide(
                                messageId = replyId,
                                animateEnter = false,
                                animatePlacement = !follow.locked,
                                onEnterFinished = {},
                            ) {
                                Spacer(Modifier.fillMaxWidth().testTag("body").replyContentSize().height(height.value))
                            }
                        }
                        item(key = "bottom", contentType = "bottom") { Spacer(Modifier.height(5.dp)) }
                    }
                }
            }
        }
        compose.runOnIdle { assertFalse(list.canScrollForward) }
    }

    @Test
    fun consecutiveLineWrapsKeepTheDrawnBottomStill() {
        mount(animated = true)
        // layoutInfo 是预估的最终高度；必须逐帧检查实际位置，不能只检查动画结束时的滚动值。
        val bottom = compose.onNodeWithTag("list").fetchSemanticsNode().boundsInRoot.bottom - 45f
        compose.mainClock.autoAdvance = false
        var previous = 320
        for (target in listOf(344, 368, 392)) {
            compose.runOnIdle { height.value = target.dp }
            repeat(5) {
                compose.mainClock.advanceTimeByFrame()
                val body = compose.onNodeWithTag("body").fetchSemanticsNode()
                assertEquals(bottom, body.boundsInRoot.bottom, 1f)
                assertTrue(body.size.height in previous..target)
                previous = body.size.height
            }
        }
        assertTrue(previous in 321..391)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { assertFalse(list.canScrollForward) }
    }

    @Test
    fun reachingBottomResumesAfterIdleEvenIfTheReplyKeepsGrowing() {
        mount(animated = false)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { follow.input(true) }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle { height.value = 480.dp }
        // 时钟暂停时新高度要几帧才落到测量上；逐帧等到 settle 之前，最多 8 帧（128ms）。
        var frames = 0
        while (!compose.runOnIdle { list.canScrollForward } && frames < 8) {
            compose.mainClock.advanceTimeByFrame()
            frames++
        }
        compose.runOnIdle {
            assertFalse(follow.locked)
            assertTrue("frames=$frames", list.canScrollForward)
        }
        compose.mainClock.advanceTimeBy(240)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            assertTrue(follow.locked)
            assertFalse(list.canScrollForward)
        }
    }

    @Test
    fun followingHandlesLargeGrowthAndStopsWhenReadingHistory() {
        mount(animated = false)
        // 一行仍看得见末项，一整个代码块会把末项挤出视口；缩短时不反向追赶。
        for (target in listOf(336, 780, 420)) {
            compose.runOnIdle { height.value = target.dp }
            compose.runOnIdle {
                assertFalse(list.canScrollForward)
                assertEquals(target + 5 - (240 - 20 - 40), list.firstVisibleItemScrollOffset)
            }
        }
        compose.runOnIdle {
            follow.input(false)
            list.requestScrollToItem(0, 32)
            height.value = 650.dp
        }
        compose.runOnIdle {
            assertEquals(32, list.firstVisibleItemScrollOffset)
            assertTrue(list.canScrollForward)
        }
    }
}

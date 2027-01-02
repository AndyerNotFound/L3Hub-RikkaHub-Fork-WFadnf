package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.MessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class ChatViewSwipeTest {
    @get:Rule val compose = createComposeRule()
    private var view by mutableStateOf(ChatPageView.Messages)
    private lateinit var progress: Animatable<Float, *>
    private val page get() = compose.onNodeWithTag("chat")

    private fun host(scrollable: Boolean = false) {
        compose.setContent {
            progress = rememberPreviewSwipeProgress(view)
            Box(
                Modifier.size(360.dp).testTag("chat")
                    .chatViewSwipe(enabled = true, view = view, progress = progress, onViewChange = { view = it }),
            ) {
                if (scrollable) {
                    Box(Modifier.horizontalScroll(rememberScrollState()).size(720.dp, 360.dp))
                }
            }
        }
    }

    @Test
    fun dragCanReverseBeforeReleaseAndCancellationNeverSwitchesPages() {
        host()
        page.performTouchInput {
            down(center)
            moveTo(center - Offset(100f, 0f))
        }
        compose.runOnIdle {
            assertTrue(progress.value in 0.1f..0.3f)
            assertEquals(ChatPageView.Messages, view)
        }
        page.performTouchInput { moveTo(center + Offset(100f, 0f)) }
        compose.runOnIdle { assertTrue(progress.value < 0f) }
        page.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(ChatPageView.Messages, view)
            assertEquals(0f, progress.value, 0f)
        }
    }

    @Test
    fun leftDragPreviewsTheTaskTreeAndCommitsOnlyOnRelease() {
        host()
        page.performTouchInput {
            down(Offset(320f, center.y))
            moveTo(Offset(60f, center.y))
        }
        compose.runOnIdle {
            assertTrue(progress.value > 0.5f)
            assertEquals(ChatPageView.Messages, view)
        }
        page.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(ChatPageView.TaskTree, view)
            assertEquals(1f, progress.value, 0f)
        }
    }

    @Test
    fun rightDragOpensMapAndReverseDragReturnsToMessages() {
        host()
        page.performTouchInput {
            down(Offset(40f, center.y))
            moveTo(Offset(320f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(ChatPageView.Map, view)
            assertEquals(-1f, progress.value, 0f)
        }
        page.performTouchInput {
            down(Offset(320f, center.y))
            moveTo(Offset(40f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(ChatPageView.Messages, view)
            assertEquals(0f, progress.value, 0f)
        }
    }

    @Test
    fun returningToBottomFollowsNewContentUnlessTheMapSelectedAnOlderMessage() {
        val user = MessageNode(messages = listOf(UIMessage.user("hi")))
        val reply = MessageNode(messages = listOf(UIMessage.assistant("hello")))
        val nodes = listOf(user, reply)
        val anchor = ChatScrollAnchorState(followReply = true)
        val list = LazyListState()
        val saved = ChatViewport(ChatPosition.Bottom, null, user.id, 0, 0)
        compose.runOnUiThread {
            restoreChatPosition(list, anchor, nodes, saved, nodeId = null)
            assertTrue(list.firstVisibleItemIndex > chatListIndex(nodes.lastIndex))
            anchor.onReadingJump()
            list.requestScrollToItem(chatListIndex(0))
            restoreChatPosition(list, anchor, nodes, saved, nodeId = null)
            assertEquals(chatListIndex(0), list.firstVisibleItemIndex)
        }
    }

    @Test
    fun shortPinnedTurnStaysAtTheTopOnTheFirstLayoutAfterEachReturn() {
        val user = MessageNode(messages = listOf(UIMessage.user("hi")))
        val reply = MessageNode(messages = listOf(UIMessage.assistant("hello")))
        val nodes = listOf(user, reply)
        val anchor = ChatScrollAnchorState()
        val list = LazyListState()
        val saved = ChatViewport(ChatPosition.Pinned(user.id, 0), user.id, reply.id, 60, 235)
        val placements = mutableListOf<Int>()
        compose.runOnUiThread { restoreChatPosition(list, anchor, nodes, saved, nodeId = null) }
        compose.setContent {
            if (!view.showsPreview) {
                val minHeight = anchor.rememberLastNodeMinHeight(list, nodes, "bottom")
                LazyColumn(
                    state = list,
                    modifier = Modifier.size(300.dp).onPlaced { placements.add(list.firstVisibleItemIndex) },
                ) {
                    item(key = "header", contentType = "header") { Spacer(Modifier.height(260.dp)) }
                    item(key = user.id, contentType = "user") { Spacer(Modifier.height(60.dp)) }
                    item(key = reply.id, contentType = "reply") {
                        Spacer(Modifier.chatAnchorMinHeight(minHeight).height(40.dp))
                    }
                    item(key = "bottom", contentType = "bottom") { Spacer(Modifier.height(5.dp)) }
                }
            }
        }
        // 不能只看静止后的结果：旧实现的下一次测量会把已经跳走的锚点推回原位。
        compose.runOnIdle { assertEquals(chatListIndex(0), placements.first()) }
        for (preview in listOf(ChatPageView.Map, ChatPageView.TaskTree)) {
            compose.runOnIdle { view = preview }
            compose.runOnIdle {
                placements.clear()
                view = ChatPageView.Messages
            }
            compose.runOnIdle { assertEquals(chatListIndex(0), placements.first()) }
        }
    }

    @Test
    fun horizontalContentGetsFirstRefusal() {
        host(scrollable = true)
        page.performTouchInput {
            down(Offset(320f, center.y))
            moveTo(Offset(140f, center.y))
            moveTo(Offset(40f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(ChatPageView.Messages, view)
            assertEquals(0f, progress.value, 0f)
        }
    }
}

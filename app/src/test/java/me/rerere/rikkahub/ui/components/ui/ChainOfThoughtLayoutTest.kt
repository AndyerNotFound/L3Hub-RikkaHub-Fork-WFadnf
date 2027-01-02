package me.rerere.rikkahub.ui.components.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.ChainOfThoughtStyle
import me.rerere.rikkahub.ui.pages.chat.isGeneratingReply
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChainOfThoughtLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `card history with visible tail opens without any tap`() {
        host {
            ChainOfThought(
                modifier = Modifier.testTag("chain"),
                steps = listOf(1, 2, 3),
                collapsedVisibleCount = 2,
            ) {
                Box(Modifier.height(30.dp).testTag("tail-$it"))
            }
        }
        compose.onNodeWithTag("chain").fetchSemanticsNode().size.let { size ->
            org.junit.Assert.assertTrue("CARD history must enter without a layout crash", size.height > 0)
        }
    }

    @Test
    fun `streaming card toggles directly between full content and collapsed`() = streaming(ChainOfThoughtStyle.CARD)

    @Test
    fun `streaming text toggles directly between full content and collapsed`() = streaming(ChainOfThoughtStyle.TEXT)

    private fun streaming(style: ChainOfThoughtStyle) {
        val loading = mutableStateOf(true)
        host { chain(style, loading.value, autoClose = true) }
        val group = compose.onNodeWithTag("chain")
        group.assertHeightIsAtLeast(320.dp)
        clickHeader()
        compose.onNodeWithTag("body").assertDoesNotExist()
        clickHeader()
        group.assertHeightIsAtLeast(320.dp)
        compose.runOnIdle { loading.value = false }
        compose.onNodeWithTag("body").assertDoesNotExist()
    }

    @Test
    fun `sticky control follows dashboard height stays clickable and leaves with its group`() {
        val dashboard = mutableStateOf(48.dp)
        val list = LazyListState()
        var clicks = 0
        compose.setContent {
            LazyColumn(
                state = list,
                modifier = Modifier.size(260.dp, 300.dp).testTag("viewport").chainStickyTop { dashboard.value.toPx() },
            ) {
                item(key = "before", contentType = "gap") { Box(Modifier.height(120.dp)) }
                item(key = "group", contentType = "group") {
                    StickyChainLayout(
                        enabled = true,
                        header = { Box(Modifier.size(240.dp, 40.dp).testTag("control").clickable { clicks++ }) },
                        steps = { Box(Modifier.size(240.dp, 600.dp)) },
                    )
                }
                item(key = "after", contentType = "gap") { Box(Modifier.height(400.dp)) }
            }
        }
        val control = compose.onNodeWithTag("control")
        fun checkTop(expected: Int) {
            val top = control.getUnclippedBoundsInRoot().top
            val origin = compose.onNodeWithTag("viewport").getUnclippedBoundsInRoot().top
            org.junit.Assert.assertEquals(expected.toFloat(), (top - origin).value, 1f)
        }
        fun scrollIntoGroup(offset: Int) {
            val px = with(compose.density) { offset.dp.roundToPx() }
            compose.runOnIdle { list.requestScrollToItem(1, px) }
        }
        checkTop(120)
        scrollIntoGroup(100)
        checkTop(48)
        scrollIntoGroup(160) // 看板高度不变，只移动列表，开关仍应吸顶。
        checkTop(48)
        compose.runOnIdle { dashboard.value = 0.dp }
        checkTop(0) // 没有限额看板时仍然吸顶，贴着顶栏下沿或视口顶部。
        compose.runOnIdle { dashboard.value = 48.dp }
        compose.runOnIdle { dashboard.value = 72.dp }
        checkTop(72)
        control.performTouchInput { click() }
        compose.runOnIdle { org.junit.Assert.assertEquals(1, clicks) }
        scrollIntoGroup(560)
        checkTop(40) // 组尾只剩 80dp，高 40dp 的按钮不能挡住下一组。
        compose.runOnIdle { list.requestScrollToItem(0) }
        checkTop(120)
    }

    @Test
    fun `sticky header hides only the body band beneath it`() {
        org.junit.Assert.assertEquals(0..0, stickyObscuredRange(0, 40, 600))
        org.junit.Assert.assertEquals(0..20, stickyObscuredRange(20, 40, 600))
        org.junit.Assert.assertEquals(60..100, stickyObscuredRange(100, 40, 600))
        org.junit.Assert.assertEquals(560..600, stickyObscuredRange(600, 40, 600))
    }

    @Test
    fun `finished card can be expanded and collapsed`() = finishedHistory(ChainOfThoughtStyle.CARD)

    @Test
    fun `finished text can be expanded and collapsed`() = finishedHistory(ChainOfThoughtStyle.TEXT)

    @Test
    fun `regenerating the latest branch before output preserves the old card height`() =
        regenerate(ChainOfThoughtStyle.CARD)

    @Test
    fun `regenerating an earlier branch preserves the old card height`() =
        regenerateEarlier(ChainOfThoughtStyle.CARD)

    @Test
    fun `regenerating latest branch before output preserves old text height`() =
        regenerate(ChainOfThoughtStyle.TEXT)

    @Test
    fun `regenerating an earlier branch preserves the old text height`() =
        regenerateEarlier(ChainOfThoughtStyle.TEXT)

    private fun finishedHistory(style: ChainOfThoughtStyle) {
        host { chain(style, loading = false) }
        clickHeader()
        compose.onNodeWithTag("body").assertHeightIsEqualTo(320.dp)
        clickHeader()
        compose.waitForIdle()
        compose.onNodeWithTag("body").assertDoesNotExist()
        clickHeader()
        compose.onNodeWithTag("body").assertHeightIsEqualTo(320.dp)
    }

    private fun regenerate(style: ChainOfThoughtStyle) {
        val oldReply = Uuid.random()
        val loading = mutableStateOf(false)
        val replyId = mutableStateOf<Uuid?>(oldReply)
        host {
            chain(style, isGeneratingReply(loading.value, false, replyId.value, oldReply, oldReply))
        }
        clickHeader()
        val before = compose.onNodeWithTag("chain").fetchSemanticsNode().size.height
        compose.runOnIdle {
            // Service clears the old ID before publishing the new generation job.
            replyId.value = null
            loading.value = true
        }
        compose.waitForIdle()
        org.junit.Assert.assertEquals(before, compose.onNodeWithTag("chain").fetchSemanticsNode().size.height)
        compose.runOnIdle { replyId.value = Uuid.random() }
        compose.waitForIdle()
        org.junit.Assert.assertEquals(before, compose.onNodeWithTag("chain").fetchSemanticsNode().size.height)
    }

    private fun regenerateEarlier(style: ChainOfThoughtStyle) {
        val oldReply = Uuid.random()
        val newReply = Uuid.random()
        val loading = mutableStateOf(false)
        val replyId = mutableStateOf<Uuid?>(oldReply)
        val selectedId = mutableStateOf(oldReply)
        val shownId = mutableStateOf(oldReply)
        host {
            chain(
                style,
                isGeneratingReply(loading.value, false, replyId.value, shownId.value, selectedId.value),
            )
        }
        clickHeader()
        val before = compose.onNodeWithTag("chain").fetchSemanticsNode().size.height
        compose.runOnIdle {
            replyId.value = null
            loading.value = true
        }
        compose.waitForIdle()
        org.junit.Assert.assertEquals(before, compose.onNodeWithTag("chain").fetchSemanticsNode().size.height)
        compose.runOnIdle {
            replyId.value = newReply
            selectedId.value = newReply
            shownId.value = newReply
        }
        compose.waitForIdle()
        org.junit.Assert.assertTrue(compose.onNodeWithTag("body").fetchSemanticsNode().size.height > 0)
    }

    @Composable
    private fun chain(style: ChainOfThoughtStyle, loading: Boolean, autoClose: Boolean = false) {
        ChainOfThought(
            modifier = Modifier.testTag("chain"),
            steps = listOf(1),
            collapsedVisibleCount = 0,
            style = style,
            collapsedSummary = { Text("Summary") },
            autoExpandWhileLoading = loading,
            collapseWhenLoadingEnds = autoClose,
        ) {
            Box(Modifier.height(320.dp).testTag("body"))
        }
    }

    private fun clickHeader() {
        compose.onAllNodes(hasClickAction())[0].performClick()
        compose.waitForIdle()
    }

    private fun host(content: @Composable () -> Unit) {
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                LazyColumn(Modifier.size(360.dp, 600.dp)) { item { content() } }
            }
        }
    }
}

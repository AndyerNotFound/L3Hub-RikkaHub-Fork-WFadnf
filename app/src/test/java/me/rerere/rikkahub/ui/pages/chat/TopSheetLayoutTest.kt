package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.rikkahub.service.ApprovalNotice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class TopSheetLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun keyboardDoesNotIncreaseWrappedSurfaceHeight() {
        val bottom = mutableStateOf(0)
        compose.setContent {
            val safe = WindowInsets(top = 24, bottom = bottom.value)
            Box(Modifier.topSheetBounds(true, safe)) {
                Box(Modifier.testTag("surface").windowInsetsPadding(safe)) {
                    Box(Modifier.height(180.dp))
                }
            }
        }
        compose.onNodeWithTag("surface").assertHeightIsEqualTo(204.dp)
        compose.runOnIdle { bottom.value = 320 }
        compose.onNodeWithTag("surface").assertHeightIsEqualTo(204.dp)
    }

    @Test
    fun removingMiddleNoticeMovesNextRowAndClearingRemovesAll() {
        val notices = mutableStateOf(listOf("Alpha", "Beta", "Gamma").map {
            ApprovalNotice(Uuid.random(), null, it, it, "tool", 0L)
        })
        compose.setContent { NoticeList(notices.value, {}, {}) }
        fun top(title: String) = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
        val middle = top("Beta")
        compose.runOnIdle { notices.value = notices.value.filterNot { it.key == "Beta" } }
        compose.waitForIdle()
        assertEquals(middle, top("Gamma"), 1f)
        compose.runOnIdle { notices.value = emptyList() }
        compose.waitForIdle()
        compose.onNodeWithText("Alpha").assertDoesNotExist()
        compose.onNodeWithText("Gamma").assertDoesNotExist()
    }
}

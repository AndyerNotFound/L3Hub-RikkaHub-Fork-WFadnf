package me.rerere.rikkahub.ui.components.dock

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FabPaddingTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a page without a dock only reserves the system inset`() {
        compose.setContent {
            DockScaffold(
                modifier = Modifier.height(224.dp).testTag("page"),
                contentWindowInsets = WindowInsets(bottom = 12.dp),
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).testTag("content"))
            }
        }
        fun bottom(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(with(compose.density) { 12.dp.toPx() }, bottom("page") - bottom("content"), 1f)
    }

    @Test
    fun `viewport keeps real insets and only the last row clears the FAB`() {
        val inset = 12.dp
        val clearance = mutableStateOf(FabStripHeight)
        compose.setContent {
            DockScaffold(
                modifier = Modifier.height(224.dp).testTag("page"),
                contentWindowInsets = WindowInsets(bottom = inset),
                fabClearance = clearance.value,
            ) { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding.viewport).testTag("list"),
                    contentPadding = PaddingValues(bottom = padding.clearance),
                ) {
                    items(30) { index ->
                        Box(Modifier.fillMaxWidth().height(32.dp).testTag("row$index"))
                    }
                }
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val page = bounds("page")
        val list = bounds("list")
        assertEquals(with(compose.density) { inset.toPx() }, page.bottom - list.bottom, 1f)
        assertTrue(bounds("row6").bottom > list.bottom - with(compose.density) { FabStripHeight.toPx() })
        compose.onNodeWithTag("list").performScrollToIndex(29)
        assertEquals(with(compose.density) { FabStripHeight.toPx() }, list.bottom - bounds("row29").bottom, 1f)
        compose.runOnIdle { clearance.value = 0.dp }
        compose.onNodeWithTag("list").performScrollToIndex(29)
        assertEquals(list, bounds("list"))
        assertEquals(list.bottom, bounds("row29").bottom, 1f)
    }

    @Test
    fun `asymmetric insets and measured bottom bars are not doubled`() {
        val bars = PaddingValues(start = 8.dp, top = 20.dp, end = 24.dp, bottom = 48.dp)
        val list = FabPadding(bars, FabStripHeight)
        assertEquals(24.dp, list.calculateLeftPadding(LayoutDirection.Rtl))
        assertEquals(8.dp, list.calculateRightPadding(LayoutDirection.Rtl))
        assertEquals(20.dp, list.calculateTopPadding())
        assertEquals(48.dp + FabStripHeight, list.calculateBottomPadding())
        assertEquals(48.dp, FabPadding(bars, 0.dp).calculateBottomPadding())
    }
}

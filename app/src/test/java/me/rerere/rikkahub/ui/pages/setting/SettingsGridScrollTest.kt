package me.rerere.rikkahub.ui.pages.setting

import android.app.Application
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.utils.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Real pointer injection: semantic scroll actions bypass the AndroidView touch regression. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class SettingsGridScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var state: LazyGridState
    private val clicks = mutableListOf<Pair<SettingsEntry, View?>>()
    private val subtitle = mutableStateOf("Details")

    @Test
    fun `dragging from a transition card reaches the last row above navigation insets`() {
        scrollToBottom(360.dp)
    }

    @Test
    fun `single column with large text still scrolls to the last row`() {
        scrollToBottom(311.dp, fontScale = 1.5f, expectedColumns = 1)
    }

    @Test
    fun `phone width keeps two legible setting cards per row`() {
        host(360.dp)
        assertVisibleCardColumns(2)
    }

    @Test
    fun `wide settings window fits a third adaptive card column`() {
        host(480.dp)
        assertVisibleCardColumns(3)
    }

    @Test
    fun `cards wrap at the available width after padding and gaps`() {
        val width = mutableStateOf(311.dp)
        host(width = { width.value })
        for ((dpWidth, columns) in listOf(311 to 1, 312 to 2, 455 to 2, 456 to 3)) {
            compose.runOnIdle { width.value = dpWidth.dp }
            assertVisibleCardColumns(columns)
        }
    }

    private fun assertVisibleCardColumns(expected: Int) {
        compose.runOnIdle {
            val cards = state.layoutInfo.visibleItemsInfo.filter { it.key is SettingsEntry }
            val row = cards.filter { it.row == cards.first().row }
            assertEquals(expected, row.size)
            assertEquals(expected, row.map { it.offset.x }.distinct().size)
            val minWidth = with(compose.density) { 136.dp.roundToPx() }
            assertTrue(row.all { it.size.width >= minWidth })
        }
    }

    @Test
    fun `touch click supplies an attached whole-card transition source without duplicate semantics`() {
        host()
        val entry = SettingsEntry.Preferences
        val node = compose.onNodeWithContentDescription(label(entry))
        node.performTouchInput { click() }
        val bounds = node.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            assertEquals(1, clicks.size)
            assertEquals(entry, clicks.single().first)
            val source = clicks.single().second
            assertNotNull(source)
            requireNotNull(source)
            assertTrue(source.isAttachedToWindow)
            assertEquals(entry.transitionName, source.transitionName)
            assertEquals(bounds.width.toInt(), source.width)
            assertEquals(bounds.height.toInt(), source.height)
            val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
            try {
                assertFalse("The snapshot must not own the touch stream", source.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        compose.onAllNodesWithContentDescription(label(entry)).assertCountEquals(1)
        compose.runOnIdle { subtitle.value = "Updated details" }
        compose.onNodeWithContentDescription(label(entry)).assertIsDisplayed()
    }

    private fun scrollToBottom(width: Dp, fontScale: Float = 1f, expectedColumns: Int = 2) {
        host(width, fontScale)
        assertVisibleCardColumns(expectedColumns)
        // Begin on the body of a View-backed card, not in an inter-card gap.
        compose.onNodeWithContentDescription(label(SettingsEntry.Preferences)).performTouchInput {
            swipe(start = center, end = Offset(center.x, 1f), durationMillis = 300L)
        }
        compose.runOnIdle {
            assertTrue(
                "A card-body drag must move the outer grid",
                state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0,
            )
            assertTrue("Dragging must cancel clicks", clicks.isEmpty())
        }
        repeat(40) {
            if (compose.runOnIdle { state.canScrollForward }) {
                compose.onNodeWithTag("grid").performTouchInput {
                    swipe(
                        start = Offset(centerX / 2f, height * 0.8f),
                        end = Offset(centerX / 2f, height * 0.2f),
                        durationMillis = 300L,
                    )
                }
            }
        }
        compose.runOnIdle {
            assertFalse(state.canScrollForward)
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.last()
            assertEquals(info.totalItemsCount - 1, last.index)
            assertTrue(last.offset.y + last.size.height <= info.viewportEndOffset - info.afterContentPadding)
            assertTrue(clicks.isEmpty())
        }
        val share = SettingsEntry.Share
        compose.onNodeWithText(title(share)).assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(share, clicks.single().first)
            assertNull(clicks.single().second)
        }
    }

    private fun host(width: Dp = 360.dp, fontScale: Float = 1f) = host({ width }, fontScale)

    private fun host(width: () -> Dp, fontScale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    Scaffold(
                        modifier = Modifier.size(width(), 480.dp),
                        topBar = { Box(Modifier.height(56.dp)) },
                        contentWindowInsets = WindowInsets(top = 24.dp, bottom = 32.dp),
                    ) { innerPadding ->
                        state = rememberLazyGridState()
                        LazyVerticalGrid(
                            columns = SettingsGridColumns,
                            state = state,
                            modifier = Modifier.size(width(), 480.dp).testTag("grid"),
                            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(GridCardGap),
                            verticalArrangement = Arrangement.spacedBy(GridCardGap),
                        ) {
                            item("profile", span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.height(64.dp))
                            }
                            settingsSections.forEach { (section, entries) ->
                                item(section, span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionHeader(section.title)
                                }
                                items(entries, key = { it }) { entry ->
                                    SettingsGridCard(
                                        entry = entry,
                                        icon = entry.icon ?: requireNotNull(SettingsEntry.Preferences.icon),
                                        subtitle = subtitle.value,
                                        onClick = { source -> clicks += entry to source },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun title(entry: SettingsEntry) = RuntimeEnvironment.getApplication().getString(entry.title)

    private fun label(entry: SettingsEntry) = "${title(entry)}, ${subtitle.value}"
}

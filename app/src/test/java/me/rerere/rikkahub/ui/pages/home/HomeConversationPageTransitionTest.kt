package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.datastore.AnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalAnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class HomeConversationPageTransitionTest {
    @get:Rule
    val compose = createComposeRule()

    private val firstAssistant = Uuid.random()
    private val secondAssistant = Uuid.random()
    private val baseFilter = HomeFilter(assistantId = firstAssistant)

    @Test
    fun switchingAssistantsCrossfadesInPlaceWithoutMovingEitherPage() {
        assertInPlaceTransition(
            fromPage = HomeConversationPage(firstAssistant, baseFilter),
            toPage = HomeConversationPage(
                secondAssistant,
                baseFilter.copy(assistantId = secondAssistant),
            ),
        )
    }

    @Test
    fun switchingFiltersCrossfadesInPlaceWithoutMovingEitherPage() {
        assertInPlaceTransition(
            fromPage = HomeConversationPage(firstAssistant, baseFilter),
            toPage = HomeConversationPage(
                firstAssistant,
                baseFilter.copy(unreadOnly = true),
            ),
        )
    }

    private fun assertInPlaceTransition(
        fromPage: HomeConversationPage,
        toPage: HomeConversationPage,
    ) {
        var currentPage by mutableStateOf(fromPage)
        compose.mainClock.autoAdvance = false

        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalAnimationSpeed provides AnimationSpeed.FAST,
                    LocalAnimationsEnabled provides true,
                ) {
                    HomeConversationPageTransition(
                        page = currentPage,
                        modifier = Modifier.size(240.dp, 320.dp).testTag("viewport"),
                    ) { renderedPage ->
                        val tag = if (renderedPage == fromPage) "fromPage" else "toPage"
                        Box(Modifier.fillMaxSize().testTag(tag))
                    }
                }
            }
        }

        val viewport = bounds("viewport")
        assertEquals(viewport, bounds("fromPage"))

        compose.runOnIdle { currentPage = toPage }
        advanceFrames(8)

        compose.onNodeWithTag("fromPage").assertExists()
        compose.onNodeWithTag("toPage").assertExists()
        assertEquals(viewport, bounds("fromPage"))
        assertEquals(viewport, bounds("toPage"))

        advanceFrames(63)
        compose.onNodeWithTag("fromPage").assertDoesNotExist()
        compose.onNodeWithTag("toPage").assertIsDisplayed()
        assertEquals(viewport, bounds("toPage"))
        compose.mainClock.autoAdvance = true
    }

    private fun bounds(tag: String) =
        compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun advanceFrames(count: Int) {
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }
}

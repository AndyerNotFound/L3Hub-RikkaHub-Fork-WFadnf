package me.rerere.rikkahub.ui.components.message

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isNotFocusable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.DpRect
import com.moriafly.salt.ui.SaltTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class AskUserSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val tool = mutableStateOf<UIMessagePart.Tool?>(questionsTool())
    private var submitted: Pair<String, String>? = null

    @Test
    fun `previous and next retain single multi and custom answers without moving navigation`() {
        host()
        val navigation = navigationBounds()
        compose.onNodeWithText("First A").performClick()
        editor().performTextInput("first draft")
        button(R.string.ask_user_question_next).performClick()
        editor().assertTextEquals("")
        compose.onNodeWithText("Second A").performClick()
        compose.onNodeWithText("Second B").performClick()
        editor().performTextInput("second draft")
        button(R.string.ask_user_question_previous).performClick()
        editor().assertTextEquals("first draft")
        assertEquals(navigation, navigationBounds())
        button(R.string.ask_user_question_previous).assertIsNotEnabled()
        button(R.string.ask_user_question_submit).performClick()
        val answers = answers()
        assertEquals("First A", answers[0].jsonObject["selected"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("first draft", answers[0].jsonObject["custom"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("Second A", "Second B"),
            answers[1].jsonObject["selected"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("second draft", answers[1].jsonObject["custom"]!!.jsonPrimitive.content)
        assertEquals("ask-motion", submitted!!.first)
        closeSheet()
    }

    @Test
    fun `skip advances through the same transition and clears only the skipped answer`() {
        host()
        compose.onNodeWithText("First A").performClick()
        editor().performTextInput("discard me")
        button(R.string.ask_user_question_skip).performClick()
        compose.onNodeWithText("Second question").assertIsDisplayed()
        compose.onNodeWithText("Second B").performClick()
        button(R.string.ask_user_question_previous).performClick()
        editor().assertTextEquals("")
        compose.onNodeWithText(text(R.string.ask_user_question_skipped)).assertIsDisplayed()
        button(R.string.ask_user_question_unskip).performClick()
        compose.onNodeWithText("First question").assertIsDisplayed()
        button(R.string.ask_user_question_submit).performClick()
        val answers = answers()
        assertTrue(answers[0].jsonObject["selected"]!!.jsonArray.isEmpty())
        assertFalse(answers[0].jsonObject.containsKey("custom"))
        assertEquals("Second B", answers[1].jsonObject["selected"]!!.jsonArray.single().jsonPrimitive.content)
        closeSheet()
    }

    @Test
    fun `all skipped remains submittable and skipping the last question never leaves the sheet`() {
        host()
        repeat(3) { button(R.string.ask_user_question_skip).performClick() }
        compose.onNodeWithText("Third question").assertIsDisplayed()
        button(R.string.ask_user_question_next).assertIsNotEnabled()
        button(R.string.ask_user_question_submit).performClick()
        assertTrue(answers().all { answer ->
            answer.jsonObject["selected"]!!.jsonArray.isEmpty() && !answer.jsonObject.containsKey("custom")
        })
        closeSheet()
    }

    @Test
    fun `outgoing editor loses focus and is disabled while rapid navigation keeps draft ownership`() {
        host()
        editor().performTextInput("first draft")
        editor().assertIsFocused()
        val navigation = navigationBounds()
        compose.mainClock.autoAdvance = false
        button(R.string.ask_user_question_next).performClick()
        advanceFrames(3)
        val outgoingEditor = hasText("first draft") and isNotEnabled()
        // A disabled text field removes Focused entirely; it cannot report false.
        compose.onNode(outgoingEditor, useUnmergedTree = true)
            .assertIsNotEnabled()
            .assert(isNotFocusable())
        compose.onAllNodes(
            (outgoingEditor or hasAnyAncestor(outgoingEditor)) and isFocused(),
            useUnmergedTree = true,
        ).assertCountEquals(0)
        assertEquals(navigation, navigationBounds())
        button(R.string.ask_user_question_next).performClick()
        advanceFrames(3)
        button(R.string.ask_user_question_previous).performClick()
        advanceFrames(63)
        compose.mainClock.autoAdvance = true
        editor().performTextInput("second draft")
        button(R.string.ask_user_question_previous).performClick()
        editor().assertTextEquals("first draft")
        button(R.string.ask_user_question_submit).performClick()
        assertEquals("first draft", answers()[0].jsonObject["custom"]!!.jsonPrimitive.content)
        assertEquals("second draft", answers()[1].jsonObject["custom"]!!.jsonPrimitive.content)
        assertFalse(answers()[2].jsonObject.containsKey("custom"))
        closeSheet()
    }

    @Test
    fun `new questions start at the top without moving the pinned custom field`() {
        tool.value = questionsTool(longFirst = true)
        host()
        val inputBounds = editor().getUnclippedBoundsInRoot()
        compose.onNodeWithText("First option 39").performScrollTo().assertIsDisplayed()
        assertEquals(inputBounds, editor().getUnclippedBoundsInRoot())
        button(R.string.ask_user_question_next).performClick()
        compose.onNodeWithText("Second question").assertIsDisplayed()
        assertEquals(inputBounds, editor().getUnclippedBoundsInRoot())
        closeSheet()
    }

    @Test
    fun `new tool call resets page and draft without animating the previous call`() {
        host()
        editor().performTextInput("old call draft")
        button(R.string.ask_user_question_next).performClick()
        compose.runOnIdle { tool.value = questionsTool().copy(toolCallId = "new-call") }
        compose.onNodeWithText("First question").assertIsDisplayed()
        editor().assertTextEquals("")
        button(R.string.ask_user_question_previous).assertIsNotEnabled()
        closeSheet()
    }

    private fun host() {
        compose.setContent {
            MaterialTheme {
                SaltTheme {
                    CompositionLocalProvider(LocalAnimationsEnabled provides true) {
                        AskUserSheet(
                            tool = tool.value,
                            onDismissRequest = { tool.value = null },
                            onSubmit = { callId, answer -> submitted = callId to answer },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun editor() = compose.onNode(hasSetTextAction() and isEnabled(), useUnmergedTree = true)

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun button(id: Int) = compose.onNodeWithText(text(id))

    private fun navigationBounds(): List<DpRect> = listOf(
        R.string.ask_user_question_previous,
        R.string.ask_user_question_next,
        R.string.ask_user_question_submit,
    ).map { button(it).getUnclippedBoundsInRoot() }

    private fun answers() = Json.parseToJsonElement(requireNotNull(submitted).second)
        .jsonObject["answers"]!!.jsonArray

    private fun advanceFrames(count: Int) {
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    private fun closeSheet() {
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { tool.value = null }
        compose.waitForIdle()
    }

    private fun questionsTool(longFirst: Boolean = false): UIMessagePart.Tool {
        val firstOptions = if (longFirst) {
            (0..39).joinToString(",") { "\"First option $it\"" }
        } else {
            "\"First A\",\"First B\""
        }
        return UIMessagePart.Tool(
            toolCallId = "ask-motion",
            toolName = "ask_user",
            input = """
                {"questions":[
                    {"id":"first","question":"First question","header":"First group",
                     "options":[$firstOptions]},
                    {"id":"second","question":"Second question","header":"Second group",
                     "multi_select":true,"options":["Second A","Second B"]},
                    {"id":"third","question":"Third question","options":[]}
                ]}
            """.trimIndent(),
        )
    }
}

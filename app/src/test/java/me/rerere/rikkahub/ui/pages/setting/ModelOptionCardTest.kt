package me.rerere.rikkahub.ui.pages.setting

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.pages.setting.components.ModelOptionCard
import me.rerere.ui.components.LocalSeparateWindow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h800dp-mdpi")
class ModelOptionCardTest {
    @get:Rule val compose = createComposeRule()

    private val draft = mutableStateOf(Model())

    private fun show(allowOcr: Boolean = true) {
        val settings = Settings()
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalSettings provides settings, LocalSeparateWindow provides true) {
                    ModelEditorMenuHost(Modifier.fillMaxSize()) { modifier ->
                        Column(modifier) {
                            ModelOptionCard(draft.value, allowOcr) { draft.value = it }
                        }
                    }
                }
            }
        }
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)
    private fun row(id: Int) = compose.onNodeWithText(text(id))
    private fun option(id: Int) = compose.onNode(hasText(text(id)) and hasAnyAncestor(isPopup()))

    private fun dismiss() {
        compose.onRoot().performTouchInput { click(Offset(10f, 10f)) }
        compose.onNode(isPopup()).assertDoesNotExist()
    }

    @Test
    fun typeSelectionDismissesAndHidesChatOptionsWithoutClearingThem() {
        val original = Model(abilities = listOf(ModelAbility.TOOL))
        draft.value = original
        show(allowOcr = false)
        row(R.string.setting_provider_page_model_type).performClick()
        option(R.string.setting_provider_page_ocr_model).assertDoesNotExist()
        option(R.string.setting_provider_page_chat_model).assertIsSelected()
        option(R.string.setting_provider_page_embedding_model).performClick()
        compose.onNode(isPopup()).assertDoesNotExist()
        row(R.string.setting_provider_page_input_modality).assertDoesNotExist()
        row(R.string.setting_provider_page_output_modality).assertDoesNotExist()
        row(R.string.setting_provider_page_abilities).assertDoesNotExist()
        compose.runOnIdle { assertEquals(original.copy(type = ModelType.EMBEDDING), draft.value) }
        row(R.string.setting_provider_page_model_type).performClick()
        option(R.string.setting_provider_page_chat_model).performClick()
        row(R.string.setting_provider_page_tool).assertExists()
        compose.runOnIdle { assertEquals(original, draft.value) }
    }

    @Test
    fun inputAndOutputAllowMultipleChangesInOneMenuAndStayIndependent() {
        show()
        row(R.string.setting_provider_page_input_modality).performClick()
        option(R.string.setting_provider_page_text).assertIsOn().performClick()
        option(R.string.setting_provider_page_image).performClick()
        option(R.string.video).performClick()
        option(R.string.setting_provider_page_image).assertIsOn()
        option(R.string.setting_provider_page_text).assertIsOff()
        dismiss()
        row(R.string.setting_provider_page_output_modality).performClick()
        option(R.string.setting_provider_page_text).assertIsOn()
        option(R.string.audio).performClick()
        dismiss()
        compose.runOnIdle {
            assertEquals(listOf(Modality.IMAGE, Modality.VIDEO), draft.value.inputModalities)
            assertEquals(listOf(Modality.TEXT, Modality.AUDIO), draft.value.outputModalities)
        }
    }

    @Test
    fun abilitiesCanBeClearedAndOcrCanBeSelectedWhenAvailable() {
        show()
        row(R.string.setting_provider_page_abilities).performClick()
        option(R.string.setting_provider_page_tool).performClick()
        option(R.string.setting_provider_page_reasoning).performClick()
        compose.runOnIdle { assertEquals(listOf(ModelAbility.TOOL, ModelAbility.REASONING), draft.value.abilities) }
        option(R.string.setting_provider_page_tool).performClick()
        option(R.string.setting_provider_page_reasoning).performClick()
        dismiss()
        row(R.string.quick_start_page_not_selected).assertExists()
        row(R.string.setting_provider_page_model_type).performClick()
        option(R.string.setting_provider_page_ocr_model).performClick()
        compose.runOnIdle { assertEquals(ModelType.OCR, draft.value.type) }
    }
}

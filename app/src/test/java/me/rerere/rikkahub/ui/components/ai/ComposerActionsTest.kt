package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.dock.ChatFabSize
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerActionsTest {
    @Test
    fun popupKeepsUnfocusedEmptyEditorMountedUntilDismissed() {
        fun visible(open: Boolean, draft: Boolean = false) =
            showEditor(InputIntent.Automatic, false, false, draft, false, menuOpen = open)
        assertEquals(true, visible(true))
        assertEquals(false, visible(false))
        assertEquals(true, visible(false, draft = true))
    }

    @Test
    fun topBarIncludesStatusInsetAndFallsBackToSafeAreaBeforeMeasurement() {
        assertEquals(96, composerHeadroomPx(88, 24, 8))
        assertEquals(32, composerHeadroomPx(0, 24, 8))
        assertEquals(56, composerHeadroomPx(40, 48, 8))
    }

    @Test
    fun readingKeepsNonEmptyDraftVisibleAndFoldsOnlyWhenEmpty() {
        assertEquals(false, showEditor(InputIntent.Reading, false, false, false, false))
        assertEquals(48.dp, ComposerButtonSize)
        assertEquals(64.dp, ChatFabSize)
        assertEquals(false, showEditor(InputIntent.Automatic, false, false, false, false))
        assertEquals(true, showEditor(InputIntent.Automatic, true, false, false, false))
        assertEquals(true, showEditor(InputIntent.Automatic, false, false, true, false))
        assertEquals(true, showEditor(InputIntent.Reading, false, false, true, false))
        assertEquals(true, showEditor(InputIntent.Reading, false, true, true, false))
    }

    @Test
    fun partialTranscriptsDoNotReplaceTheActiveMicrophone() {
        assertEquals(false, showEditor(InputIntent.Dictating, false, false, true, true))
        assertEquals(true, showEditor(InputIntent.Dictating, false, false, true, false))
        assertEquals(false, showEditor(InputIntent.Dictating, false, false, false, false))
        assertEquals(true, showEditor(InputIntent.Automatic, false, false, false, true))
    }

    @Test
    fun draftAndRunningCoexistButAttentionAndRecordingTakePriority() {
        assertEquals(FabAppearance(ChatStatus.Editing, true, false), fabAppearance(ChatStatus.Running, true, false))
        assertEquals(FabAppearance(ChatStatus.Done, false, false), fabAppearance(ChatStatus.Done, false, false))
        assertEquals(false, fabAppearance(ChatStatus.Running, true, true).ring)
        for (status in listOf(ChatStatus.Failed, ChatStatus.Awaiting, ChatStatus.Archived)) {
            assertEquals(FabAppearance(status, false, false), fabAppearance(status, true, false))
        }
    }

    @Test
    fun queueSettingControlsSendAndStopIndependentlyOfQueueCount() {
        for (count in listOf(0, 3)) {
            for (enabled in listOf(false, true)) {
                val states = listOf(false to false, false to true, true to false, true to true)
                val buttons = states.map { (running, draft) -> ComposerActions(running, draft, count, enabled) }
                assertEquals(listOf(false, true, true, true), buttons.map { it.send })
                assertEquals(listOf(false, true, false, enabled), buttons.map { it.tapSends })
                assertEquals(listOf(false, false, true, !enabled), buttons.map { it.stop })
                assertEquals(List(3) { count > 0 } + true, buttons.map { it.interject })
            }
        }
    }

    @Test
    fun queuedEditSavesInsteadOfStoppingAndEmptyEditCannotSubmit() {
        val edit = ComposerActions(true, true, 1, queueEnabled = false, editingQueue = true)
        assertEquals(true, edit.tapSends)
        assertEquals(false, edit.stop)
        assertEquals(false, edit.copy(draft = false).send)
    }
}

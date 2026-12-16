package me.rerere.rikkahub.ui.components.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentDisplayNameTest {
    @Test fun preservesLongNamesAndSpacesWithoutAddingDecorations() {
        val name = "报告  A - 2026-12-17 final version.pdf"
        assertEquals(name, attachmentDisplayName(name))
        assertEquals("a b.txt", attachmentDisplayName("a\r\nb.txt"))
    }
}

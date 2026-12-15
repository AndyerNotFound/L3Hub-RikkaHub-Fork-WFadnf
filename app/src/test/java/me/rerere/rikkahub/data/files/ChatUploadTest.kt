package me.rerere.rikkahub.data.files

import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.transformers.readUploadText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ChatUploadTest {
    @Test
    fun originalsRemainDocuments() {
        for (name in listOf("a.AGC", "p.dng", "a.JXL", "b.tta", "archive.unknown", "README")) {
            assertEquals(UIMessagePart.Document("url", name, "application/octet-stream"), chatUpload("url", name, null))
        }
        assertEquals(UIMessagePart.Audio("url"), chatUpload("url", "voice.WAV", null))
    }

    @Test
    fun onlyBoundedTextIsInlined() {
        val file = File.createTempFile("upload", ".unknown")
        try {
            file.writeText("你好")
            assertEquals("你好", readUploadText(file))
            file.writeBytes(byteArrayOf(0, 42))
            assertNull(readUploadText(file))
            file.writeBytes(byteArrayOf(-1))
            assertNull(readUploadText(file))
            file.writeBytes(ByteArray(2097153) { 65 })
            assertNull(readUploadText(file))
        } finally {
            file.delete()
        }
    }
}

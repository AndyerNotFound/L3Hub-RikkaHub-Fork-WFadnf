package me.rerere.ai.util

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioMimeTest {
    @Test
    fun recordingsAreNotLabeledMp3() {
        assertEquals("audio/wav", UIMessagePart.Audio("file:///voice.WAV").audioMimeType())
        assertEquals("audio/mpeg", UIMessagePart.Audio("file:///music.mp3").audioMimeType())
        assertEquals("application/octet-stream", UIMessagePart.Audio("file:///song.tta").audioMimeType())
    }
}

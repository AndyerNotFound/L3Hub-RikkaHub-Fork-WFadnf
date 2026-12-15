package me.rerere.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavTest {
    @Test
    fun monoPcmHeader() {
        val bytes = pcmToWav(ByteArray(32000), 16000)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", bytes.decodeToString(0, 4))
        assertEquals("WAVE", bytes.decodeToString(8, 12))
        assertEquals(bytes.size - 8, header.getInt(4))
        assertEquals(16000, header.getInt(24))
        assertEquals(32000, header.getInt(40))
    }
}

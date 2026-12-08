package com.sheepclass.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmUtilsTest {

    @Test
    fun encodePcm16MonoToWavWritesValid44ByteHeaderAndPayload() {
        val pcm = ByteArray(1024) { idx -> (idx % 127).toByte() }
        val wav = PcmUtils.encodePcm16MonoToWav(pcm, sampleRate = 16_000)

        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("fmt ", String(wav, 12, 4))
        assertEquals("data", String(wav, 36, 4))

        val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + pcm.size, bb.getInt(4))
        assertEquals(16, bb.getInt(16))
        assertEquals(1.toShort(), bb.getShort(20)) // PCM
        assertEquals(1.toShort(), bb.getShort(22)) // Mono
        assertEquals(16_000, bb.getInt(24)) // Sample rate
        assertEquals(32_000, bb.getInt(28)) // Byte rate
        assertEquals(2.toShort(), bb.getShort(32)) // Block align
        assertEquals(16.toShort(), bb.getShort(34)) // Bits per sample
        assertEquals(pcm.size, bb.getInt(40))
    }
}

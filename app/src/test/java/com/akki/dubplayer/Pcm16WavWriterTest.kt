package com.akki.dubplayer

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Pcm16WavWriterTest {
    @Test fun writesValidMonoPcm16WaveHeaderAndSamples() {
        val output = ByteArrayOutputStream()
        Pcm16WavWriter.write(
            Pcm16MixResult(shortArrayOf(0x1234, -2), 8_000, 1),
            output
        )
        val bytes = output.toByteArray()
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(36, littleEndianInt(bytes, 4))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals(8_000, littleEndianInt(bytes, 24))
        assertEquals(16_000, littleEndianInt(bytes, 28))
        assertEquals(2, bytes[32].toInt() and 0xFF)
        assertEquals(16, bytes[34].toInt() and 0xFF)
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(4, littleEndianInt(bytes, 40))
        assertEquals(44, bytes.size)
        assertEquals(0x34, bytes[44 - 4].toInt() and 0xFF)
        assertEquals(0x12, bytes[44 - 3].toInt() and 0xFF)
        assertEquals(0xFE, bytes[44 - 2].toInt() and 0xFF)
        assertEquals(0xFF, bytes[44 - 1].toInt() and 0xFF)
    }

    @Test fun writesStereoFormatAndCorrectByteRate() {
        val output = ByteArrayOutputStream()
        Pcm16WavWriter.write(
            Pcm16MixResult(shortArrayOf(1, -1), 48_000, 2),
            output
        )
        val bytes = output.toByteArray()
        assertEquals(2, bytes[22].toInt() and 0xFF)
        assertEquals(0x00, bytes[28].toInt() and 0xFF)
        assertEquals(0xEE, bytes[29].toInt() and 0xFF)
        assertEquals(0x02, bytes[30].toInt() and 0xFF)
        assertEquals(0x00, bytes[31].toInt() and 0xFF)
        assertEquals(4, bytes[32].toInt() and 0xFF)
    }

    @Test fun rejectsInvalidPcmBeforeWritingAnyBytes() {
        val output = ByteArrayOutputStream()
        val result = runCatching {
            Pcm16WavWriter.write(Pcm16MixResult(shortArrayOf(1, 2, 3), 8_000, 2), output)
        }
        assertTrue(result.isFailure)
        assertEquals(0, output.size())
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}

package com.akki.dubplayer

import android.media.AudioFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Pcm16SampleConverterTest {
    @Test fun convertsLittleEndianPcm16() {
        val bytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putShort((-1234).toShort()).putShort(2345).array()
        assertArrayEquals(shortArrayOf((-1234).toShort(), 2345), Pcm16SampleConverter.convert(bytes, AudioFormat.ENCODING_PCM_16BIT))
    }

    @Test fun convertsFloatPcmAndClampsRange() {
        val bytes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(-1f).putFloat(0.5f).putFloat(2f).array()
        assertArrayEquals(shortArrayOf(Short.MIN_VALUE, 16383, Short.MAX_VALUE), Pcm16SampleConverter.convert(bytes, AudioFormat.ENCODING_PCM_FLOAT))
    }

    @Test fun convertsUnsignedPcm8ToSignedPcm16() {
        assertArrayEquals(shortArrayOf(Short.MIN_VALUE, 0, 32512), Pcm16SampleConverter.convert(byteArrayOf(0, 128.toByte(), 255.toByte()), AudioFormat.ENCODING_PCM_8BIT))
    }

    @Test fun rejectsIncompletePcm16Sample() {
        assertThrows(IllegalArgumentException::class.java) {
            Pcm16SampleConverter.convert(byteArrayOf(1), AudioFormat.ENCODING_PCM_16BIT)
        }
    }

    @Test fun rejectsUnsupportedEncoding() {
        assertThrows(UnsupportedAudioTrackException::class.java) {
            Pcm16SampleConverter.convert(byteArrayOf(1, 2), 999)
        }
    }

    @Test fun decodedPcmExposesFrameCountAndDuration() {
        val decoded = DecodedMovieAudioPcm(ShortArray(48_000), 24_000, 2)
        assertEquals(24_000, decoded.frameCount)
        assertEquals(1_000L, decoded.durationMs)
    }

    @Test fun decodedPcmRejectsIncompleteFrames() {
        assertThrows(IllegalArgumentException::class.java) {
            DecodedMovieAudioPcm(shortArrayOf(1, 2, 3), 48_000, 2)
        }
    }

    @Test fun decodedPcmRejectsUnsupportedSampleRate() {
        assertThrows(IllegalArgumentException::class.java) {
            DecodedMovieAudioPcm(shortArrayOf(1, 2), 4_000, 2)
        }
    }
}

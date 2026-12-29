package com.akki.dubplayer

import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Pcm16WhisperAudioWindowReaderTest {
    @Test fun resamplesStereo48KhzToMono16KhzWithinRequestedWindow() {
        val directory = createTempDirectory().toFile()
        val store = Pcm16FileStore.create(directory, 48_000, 2)
        try {
            val samples = ShortArray(48_000 * 2) { index ->
                if (index % 2 == 0) 16_384 else 16_384
            }
            store.append(samples)

            val result = Pcm16WhisperAudioWindowReader().readWindow(store, 250L, 750L)

            assertEquals(8_000, result.size)
            result.forEach { assertEquals(16_384f / Short.MAX_VALUE, it, 0.0001f) }
        } finally {
            store.delete()
            directory.deleteRecursively()
        }
    }

    @Test fun preservesMono16KhzSamplesAndWindowLength() {
        val directory = createTempDirectory().toFile()
        val store = Pcm16FileStore.create(directory, 16_000, 1)
        try {
            store.append(ShortArray(16_000) { (it - 8_000).toShort() })

            val result = Pcm16WhisperAudioWindowReader().readWindow(store, 100L, 200L)

            assertEquals(1_600, result.size)
            assertEquals((-6_400).toFloat() / Short.MAX_VALUE, result.first(), 0.0001f)
            val expectedLast = store.readFrames(3_199L, 1)[0].toFloat() / Short.MAX_VALUE
            assertEquals(expectedLast, result.last(), 0.0001f)
        } finally {
            store.delete()
            directory.deleteRecursively()
        }
    }

    @Test fun rejectsWindowsOutsideStoredAudio() {
        val directory = createTempDirectory().toFile()
        val store = Pcm16FileStore.create(directory, 16_000, 1)
        try {
            store.append(ShortArray(1_600) { 1 })
            assertThrows(IllegalArgumentException::class.java) {
                Pcm16WhisperAudioWindowReader().readWindow(store, 0L, 101L)
            }
        } finally {
            store.delete()
            directory.deleteRecursively()
        }
    }
}

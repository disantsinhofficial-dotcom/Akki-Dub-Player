package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SherpaWhisperOfflineRecognizerTest {
    @Test fun rejectsMissingModelFilesBeforeNativeRecognizerInitialization() {
        val root = Files.createTempDirectory("akki-whisper-missing-").toFile()
        try {
            val files = WhisperTinyEnglishModelFiles(
                File(root, WhisperTinyEnglishModelStore.ENCODER_FILE),
                File(root, WhisperTinyEnglishModelStore.DECODER_FILE),
                File(root, WhisperTinyEnglishModelStore.TOKENS_FILE)
            )
            val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SherpaWhisperOfflineRecognizer(files)
            }
            assertTrue(error.message!!.contains("not installed"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun recognitionResultPreservesTokenAndTimestampOrder() {
        val result = WhisperOfflineRecognition(
            "hello world", listOf("hello", " world"), listOf(0.0f, 0.5f)
        )
        assertEquals("hello world", result.text)
        assertEquals(listOf("hello", " world"), result.tokens)
        assertEquals(listOf(0.0f, 0.5f), result.timestampsSeconds)
    }
}

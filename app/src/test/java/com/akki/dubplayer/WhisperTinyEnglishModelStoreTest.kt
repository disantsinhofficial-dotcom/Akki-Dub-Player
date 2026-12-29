package com.akki.dubplayer

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperTinyEnglishModelStoreTest {
    @Test
    fun modelIsNotInstalledUntilAllThreeFilesExistAndAreNonEmpty() {
        val directory = Files.createTempDirectory("akki-whisper-model").toFile()
        try {
            val files = WhisperTinyEnglishModelFiles(
                encoder = File(directory, WhisperTinyEnglishModelStore.ENCODER_FILE),
                decoder = File(directory, WhisperTinyEnglishModelStore.DECODER_FILE),
                tokens = File(directory, WhisperTinyEnglishModelStore.TOKENS_FILE)
            )

            assertFalse(files.isInstalled)
            files.encoder.writeBytes(byteArrayOf(1))
            files.decoder.writeBytes(byteArrayOf(1))
            assertFalse(files.isInstalled)
            files.tokens.writeText("token table")
            assertTrue(files.isInstalled)
            files.tokens.writeBytes(byteArrayOf())
            assertFalse(files.isInstalled)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun modelManifestUsesThreePinnedEnglishOnlyQuantizedArtifacts() {
        val files = WhisperTinyEnglishModelStore.MODEL_FILES

        assertTrue(files.any { it.name == WhisperTinyEnglishModelStore.ENCODER_FILE })
        assertTrue(files.any { it.name == WhisperTinyEnglishModelStore.DECODER_FILE })
        assertTrue(files.any { it.name == WhisperTinyEnglishModelStore.TOKENS_FILE })
        assertTrue(files.all { it.url.startsWith("https://huggingface.co/") })
    }
}

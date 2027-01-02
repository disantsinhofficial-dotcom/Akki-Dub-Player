package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class IndicTrans2HindiModelStoreTest {
    @Test
    fun manifestContainsAllRequiredEnglishToHindiArtifactsWithPinnedDigests() {
        val files = IndicTrans2HindiModelStore.MODEL_FILES

        assertEquals(
            setOf(
                IndicTrans2HindiModelStore.ENCODER_FILE,
                IndicTrans2HindiModelStore.DECODER_FILE,
                IndicTrans2HindiModelStore.SOURCE_BPE_FILE,
                IndicTrans2HindiModelStore.TARGET_BPE_FILE,
                IndicTrans2HindiModelStore.META_FILE
            ),
            files.map { it.fileName }.toSet()
        )
        assertTrue(files.all { it.url.startsWith("https://huggingface.co/") })
        assertTrue(files.all { it.sizeBytes > 0L && it.sha256.matches(Regex("[0-9a-f]{64}")) })
    }

    @Test
    fun modelPackIsNotInstalledUntilEveryRequiredFileExists() {
        val directory = Files.createTempDirectory("akki-indictrans2").toFile()
        try {
            val files = IndicTrans2HindiModelFiles.fromDirectory(directory)
            assertFalse(files.isInstalled)

            IndicTrans2HindiModelStore.MODEL_FILES.forEach {
                File(directory, it.fileName).writeText("placeholder")
            }
            assertTrue(files.isInstalled)
            File(directory, IndicTrans2HindiModelStore.DECODER_FILE).writeBytes(byteArrayOf())
            assertFalse(files.isInstalled)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun artifactValidationChecksExactLengthAndSha256() {
        val directory = Files.createTempDirectory("akki-indictrans2-digest").toFile()
        try {
            val content = "known model test fixture".toByteArray()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(content).joinToString("") { "%02x".format(it) }
            val artifact = IndicTrans2HindiModelStore.ModelArtifact(
                fileName = "fixture.bin",
                url = "https://example.com/fixture.bin",
                sizeBytes = content.size.toLong(),
                sha256 = digest
            )
            val file = File(directory, artifact.fileName)
            val store = IndicTrans2HindiModelStore()

            file.writeBytes(content)
            assertTrue(store.isValidArtifact(file, artifact))
            file.appendText("tampered")
            assertFalse(store.isValidArtifact(file, artifact))
        } finally {
            directory.deleteRecursively()
        }
    }
}

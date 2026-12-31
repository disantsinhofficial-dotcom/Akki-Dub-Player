package com.akki.dubplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SherpaOnnxSpeakerModelStoreTest {
    @Test
    fun rejectsMissingAndWrongSizedModelFiles() {
        val directory = Files.createTempDirectory("akki-speaker-model-test").toFile()
        val store = SherpaOnnxSpeakerModelStore()
        val missing = File(directory, "missing.onnx")
        val invalid = File(directory, "invalid.onnx").apply { writeText("not a model") }

        assertFalse(store.isValidModel(missing))
        assertFalse(store.isValidModel(invalid))
        directory.deleteRecursively()
    }
}

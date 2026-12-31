package com.akki.dubplayer

import android.content.Context
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.Mockito

class OfflineSpeakerDiarizationEngineProviderTest {
    @Test
    fun createsExistingOfflineEngineWhenInstalledModelIsValid() {
        val directory = createTempDirectory("akki-speaker-provider").toFile()
        val context = Mockito.mock(Context::class.java)
        Mockito.doReturn(context).when(context).applicationContext
        Mockito.doReturn(directory).when(context).filesDir
        try {
            val provider = OfflineSpeakerDiarizationEngineProvider(
                modelValidator = { it.parentFile == File(directory, SherpaOnnxSpeakerModelStore.MODEL_DIRECTORY) &&
                    it.name == SherpaOnnxSpeakerModelStore.MODEL_FILE_NAME }
            )
            val engine = provider.create(context)
            assertEquals("sherpa-onnx-speaker-embedding", engine.engineId)
            assertEquals(DubbingMode.OFFLINE, engine.mode)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun refusesToStartWhenOfflineModelIsNotInstalledOrVerified() {
        val directory = createTempDirectory("akki-speaker-provider-missing").toFile()
        val context = Mockito.mock(Context::class.java)
        Mockito.doReturn(context).when(context).applicationContext
        Mockito.doReturn(directory).when(context).filesDir
        try {
            val provider = OfflineSpeakerDiarizationEngineProvider(modelValidator = { false })
            val error = assertThrows(IllegalArgumentException::class.java) {
                provider.create(context)
            }
            org.junit.Assert.assertTrue(error.message!!.contains("Install and verify"))
        } finally {
            directory.deleteRecursively()
        }
    }
}

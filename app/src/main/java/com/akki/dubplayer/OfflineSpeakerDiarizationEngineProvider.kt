package com.akki.dubplayer

import android.content.Context
import java.io.File

/**
 * Resolves the already-installed offline speaker model into the existing
 * diarization engine. It never downloads a model during a movie operation.
 */
class OfflineSpeakerDiarizationEngineProvider(
    private val modelValidator: (File) -> Boolean = SherpaOnnxSpeakerModelStore()::isValidModel,
    private val runtimeFactory: SpeakerEmbeddingRuntimeFactory = SherpaOnnxSpeakerEmbeddingRuntimeFactory()
) {
    fun create(context: Context): SherpaOnnxSpeakerDiarizationEngine {
        val appContext = context.applicationContext ?: context
        val modelFile = File(
            File(appContext.filesDir, SherpaOnnxSpeakerModelStore.MODEL_DIRECTORY),
            SherpaOnnxSpeakerModelStore.MODEL_FILE_NAME
        )
        require(modelValidator(modelFile)) {
            "Install and verify the offline speaker model in Dubbing workspace before starting Hindi dubbing."
        }
        return SherpaOnnxSpeakerDiarizationEngine(
            context = appContext,
            modelFile = modelFile,
            runtimeFactory = runtimeFactory
        )
    }
}

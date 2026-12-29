package com.akki.dubplayer

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable

/**
 * Owns the Sherpa-ONNX Whisper Tiny English native recognizer.
 * Input audio must be mono Float32 at 16 kHz; callers own window extraction
 * and mapping chunk-local timestamps to the movie timeline.
 */
class SherpaWhisperOfflineRecognizer(
    private val modelFiles: WhisperTinyEnglishModelFiles,
    private val threadCount: Int = 1
) : Closeable {
    private val recognizer: OfflineRecognizer

    init {
        require(modelFiles.isInstalled) { "Whisper Tiny English model files are not installed." }
        require(threadCount in 1..4) { "Whisper thread count must be between 1 and 4." }

        val whisper = OfflineWhisperModelConfig.builder()
            .setEncoder(modelFiles.encoder.absolutePath)
            .setDecoder(modelFiles.decoder.absolutePath)
            .setLanguage("en")
            .setTask("transcribe")
            .setEnableSegmentTimestamps(true)
            .build()
        val model = OfflineModelConfig.builder()
            .setWhisper(whisper)
            .setTokens(modelFiles.tokens.absolutePath)
            .setNumThreads(threadCount)
            .setDebug(false)
            .setProvider("cpu")
            .setModelType("whisper")
            .build()
        val config = OfflineRecognizerConfig.builder()
            .setOfflineModelConfig(model)
            .setDecodingMethod("greedy_search")
            .build()
        recognizer = OfflineRecognizer(config)
    }

    private val nativeLock = Any()

    suspend fun transcribe(samples: FloatArray): WhisperOfflineRecognition = withContext(Dispatchers.Default) {
        require(samples.isNotEmpty()) { "Whisper audio window is empty." }
        require(samples.all { it.isFinite() }) { "Whisper audio contains non-finite samples." }
        synchronized(nativeLock) {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, Pcm16WhisperAudioWindowReader.WHISPER_SAMPLE_RATE_HZ)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                WhisperOfflineRecognition(
                    text = result.text.trim(),
                    tokens = result.tokens.toList(),
                    timestampsSeconds = result.timestamps.toList()
                )
            } finally {
                stream.release()
            }
        }
    }

    override fun close() {
        synchronized(nativeLock) {
            recognizer.release()
        }
    }
}

data class WhisperOfflineRecognition(
    val text: String,
    val tokens: List<String>,
    val timestampsSeconds: List<Float>
)

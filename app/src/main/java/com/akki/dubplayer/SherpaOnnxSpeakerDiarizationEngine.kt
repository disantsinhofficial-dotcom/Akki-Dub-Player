package com.akki.dubplayer

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.sqrt

/**
 * Compares bounded speaker embeddings for transcript turns. Movie decoding
 * reuses the existing file-backed MovieAudioPcmDecoder implementation.
 */
class SherpaOnnxSpeakerDiarizationEngine(
    context: Context,
    private val modelFile: File,
    private val decodeAudio: SpeakerDiarizationAudioDecoder =
        SpeakerDiarizationAudioDecoder { file ->
            MovieAudioPcmDecoder().decodeToFile(
                context.applicationContext,
                Uri.fromFile(file),
                context.cacheDir
            )
        },
    private val runtimeFactory: SpeakerEmbeddingRuntimeFactory = SherpaOnnxSpeakerEmbeddingRuntimeFactory(),
    private val windowReader: Pcm16WhisperAudioWindowReader = Pcm16WhisperAudioWindowReader()
) : SpeakerDiarizationEngine {

    override val engineId = "sherpa-onnx-speaker-embedding"
    override val mode = DubbingMode.OFFLINE

    override suspend fun identify(request: SpeakerDiarizationRequest) = withContext(Dispatchers.IO) {
        val audioFile = requireNotNull(request.audioFile) {
            "Offline speaker identification requires extracted movie audio."
        }
        require(audioFile.isFile && audioFile.length() > 0L) {
            "The extracted movie audio file is missing or empty."
        }
        require(modelFile.isFile && modelFile.length() > 0L) {
            "Install the offline speaker recognition model before identifying characters."
        }

        val pcm = decodeAudio.decode(audioFile)
        try {
            require(pcm.frameCount > 0L) { "Decoded movie audio is empty." }
            val durationMs = Math.multiplyExact(pcm.frameCount, 1_000L) / pcm.sampleRateHz
            val runtime = runtimeFactory.create(modelFile)
            try {
                val coroutineContext = currentCoroutineContext()
            require(request.dialogue.isNotEmpty()) { "There is no dialogue to identify." }
            val assignments = request.dialogue.mapIndexed { index, line ->
                    coroutineContext.ensureActive()
                    require(line.startMs < durationMs) {
                        "Dialogue ${line.dialogueId} starts beyond decoded audio."
                    }
                    val startMs = line.startMs
                    val endMs = line.endMs.coerceAtMost(durationMs)
                    if (endMs - startMs < MIN_TURN_DURATION_MS) {
                        SpeakerAssignment(line.dialogueId, "speaker-unverified-${line.dialogueId}", confidence = 0f)
                    } else {
                        val durationMs = endMs - startMs
                        val windowCount = ((durationMs - 1L) / MAX_WINDOW_MS + 1L).toInt()
                        val embeddings = ArrayList<FloatArray>(windowCount)
                        repeat(windowCount) { windowIndex ->
                            coroutineContext.ensureActive()
                            val relativeStart = durationMs * windowIndex / windowCount
                            val relativeEnd = durationMs * (windowIndex + 1L) / windowCount
                            val samples = windowReader.readWindow(
                                pcm,
                                startMs + relativeStart,
                                startMs + relativeEnd
                            )
                            embeddings += runtime.computeEmbedding(samples, TARGET_SAMPLE_RATE_HZ)
                        }
                        SpeakerAssignment(line.dialogueId, runtime.matchOrRegister(averageAndNormalize(embeddings)))
                    }
                }
                SpeakerDiarizationResponse(assignments)
            } finally {
                runtime.close()
            }
        } finally {
            pcm.delete()
        }
    }

    private fun averageAndNormalize(embeddings: List<FloatArray>): FloatArray {
        require(embeddings.isNotEmpty()) { "No speaker embeddings were produced." }
        val dimension = embeddings.first().size
        require(dimension > 0 && embeddings.all { it.size == dimension }) {
            "Speaker embedding dimensions do not match."
        }
        val mean = FloatArray(dimension) { index ->
            embeddings.sumOf { it[index].toDouble() }.div(embeddings.size).toFloat()
        }
        val norm = sqrt(mean.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(norm.isFinite() && norm > 0f) { "Speaker embedding is invalid." }
        return FloatArray(dimension) { mean[it] / norm }
    }

    companion object {
        const val MIN_TURN_DURATION_MS = 1_000L
        const val MAX_WINDOW_MS = 15_000L
        const val TARGET_SAMPLE_RATE_HZ = 16_000
    }
}

fun interface SpeakerDiarizationAudioDecoder {
    /** The engine owns and deletes the returned temporary PCM store. */
    suspend fun decode(audioFile: File): Pcm16FileStore
}

interface SpeakerEmbeddingRuntime : Closeable {
    fun computeEmbedding(samples: FloatArray, sampleRateHz: Int): FloatArray
    fun matchOrRegister(embedding: FloatArray): String
}

fun interface SpeakerEmbeddingRuntimeFactory {
    fun create(modelFile: File): SpeakerEmbeddingRuntime
}

class SherpaOnnxSpeakerEmbeddingRuntimeFactory(
    private val similarityThreshold: Float = DEFAULT_SIMILARITY_THRESHOLD,
    private val numThreads: Int = 1
) : SpeakerEmbeddingRuntimeFactory {
    init {
        require(similarityThreshold in 0f..1f)
        require(numThreads > 0)
    }

    override fun create(modelFile: File): SpeakerEmbeddingRuntime {
        require(modelFile.isFile && modelFile.length() > 0L) { "Speaker recognition model is missing." }
        val config = SpeakerEmbeddingExtractorConfig.builder()
            .setModel(modelFile.absolutePath)
            .setNumThreads(numThreads)
            .setDebug(false)
            .setProvider("cpu")
            .build()
        val extractor = SpeakerEmbeddingExtractor(config)
        return try {
            SherpaOnnxSpeakerEmbeddingRuntime(
                extractor,
                SpeakerEmbeddingManager(extractor.getDim()),
                similarityThreshold
            )
        } catch (error: Throwable) {
            extractor.release()
            throw error
        }
    }

    companion object {
        const val DEFAULT_SIMILARITY_THRESHOLD = 0.6f
    }
}

private class SherpaOnnxSpeakerEmbeddingRuntime(
    private val extractor: SpeakerEmbeddingExtractor,
    private val manager: SpeakerEmbeddingManager,
    private val threshold: Float
) : SpeakerEmbeddingRuntime {
    private var nextSpeakerNumber = 1
    private var closed = false

    override fun computeEmbedding(samples: FloatArray, sampleRateHz: Int): FloatArray {
        check(!closed) { "Speaker embedding runtime is closed." }
        require(sampleRateHz == 16_000 && samples.size >= sampleRateHz) {
            "Speaker embeddings require at least one second of 16 kHz audio."
        }
        val stream: OnlineStream = extractor.createStream()
        return try {
            stream.acceptWaveform(samples, sampleRateHz)
            stream.inputFinished()
            extractor.compute(stream).also { embedding ->
                require(embedding.isNotEmpty() && embedding.all(Float::isFinite)) {
                    "Sherpa returned an invalid speaker embedding."
                }
            }
        } finally {
            stream.release()
        }
    }

    override fun matchOrRegister(embedding: FloatArray): String {
        check(!closed) { "Speaker embedding runtime is closed." }
        val match = manager.search(embedding, threshold)
        if (match.isNotBlank()) return match
        val id = "speaker-${nextSpeakerNumber++}"
        check(manager.add(id, embedding)) { "Could not register speaker identity." }
        return id
    }

    override fun close() {
        if (!closed) {
            closed = true
            try {
                manager.release()
            } finally {
                extractor.release()
            }
        }
    }
}

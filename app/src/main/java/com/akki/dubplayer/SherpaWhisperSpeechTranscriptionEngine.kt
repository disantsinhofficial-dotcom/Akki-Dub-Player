package com.akki.dubplayer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException

/**
 * Connects Sherpa-ONNX Whisper to the existing transcription contract.
 * A batch decodes its shared extracted soundtrack once, then reads each
 * requested 16 kHz mono window from the same temporary file-backed PCM store.
 */
class SherpaWhisperSpeechTranscriptionEngine(
    context: Context,
    modelFiles: WhisperTinyEnglishModelFiles,
    private val decoder: MovieAudioPcmDecoder = MovieAudioPcmDecoder(),
    private val windowReader: Pcm16WhisperAudioWindowReader = Pcm16WhisperAudioWindowReader(),
    private val recognizer: SherpaWhisperOfflineRecognizer = SherpaWhisperOfflineRecognizer(modelFiles)
) : SpeechTranscriptionEngine, java.io.Closeable {
    private val appContext = context.applicationContext

    override val engineId: String = "sherpa-whisper-tiny-en"
    override val mode: DubbingMode = DubbingMode.OFFLINE

    override suspend fun transcribe(
        request: SpeechTranscriptionRequest
    ): SpeechTranscriptionResponse = transcribeBatch(listOf(request)).single()

    override suspend fun transcribeBatch(
        requests: List<SpeechTranscriptionRequest>,
        onProgress: (completedChunks: Int, totalChunks: Int) -> Unit
    ): List<SpeechTranscriptionResponse> {
        require(requests.isNotEmpty()) { "Transcription batch has no audio chunks." }
        require(requests.all { it.audioFilePath == requests.first().audioFilePath }) {
            "Whisper batch must reference one shared extracted audio file."
        }
        require(requests.all {
            it.languageTag.substringBefore('-').equals("en", ignoreCase = true)
        }) {
            "The installed Whisper Tiny model supports English transcription only."
        }

        val source = File(requests.first().audioFilePath)
        require(source.isFile && source.canRead()) {
            "The extracted movie audio file is unavailable."
        }

        var pcm: Pcm16FileStore? = null
        try {
            pcm = decoder.decodeToFile(appContext, Uri.fromFile(source), appContext.cacheDir)
            return requests.mapIndexed { index, request ->
                val samples = windowReader.readWindow(pcm, request.chunkStartMs, request.chunkEndMs)
                val result = recognizer.transcribe(samples)
                val dialogue = WhisperTranscriptMapper.toDialogue(
                    result,
                    request.chunkEndMs - request.chunkStartMs
                )
                onProgress(index + 1, requests.size)
                SpeechTranscriptionResponse(
                    detectedLanguageTag = "en-US",
                    dialogue = listOfNotNull(dialogue)
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            throw error
        } finally {
            pcm?.let { runCatching { it.delete() } }
        }
    }

    override fun close() = recognizer.close()
}

/** Converts Whisper token timestamps into one validated chunk-local dialogue span. */
internal object WhisperTranscriptMapper {
    fun toDialogue(
        result: WhisperOfflineRecognition,
        chunkDurationMs: Long
    ): TranscribedDialogue? {
        require(chunkDurationMs > 0L) { "Chunk duration must be positive." }
        val text = result.text.trim()
        if (text.isEmpty()) return null

        val validTimes = result.timestampsSeconds
            .filter { it.isFinite() && it >= 0f }
            .map { (it.toDouble() * 1_000.0).toLong() }
            .filter { it < chunkDurationMs }
        val startMs = validTimes.minOrNull() ?: 0L
        val proposedEnd = validTimes.maxOrNull()?.plus(500L) ?: chunkDurationMs
        val endMs = proposedEnd.coerceAtMost(chunkDurationMs)
            .coerceAtLeast((startMs + 1L).coerceAtMost(chunkDurationMs))
        return TranscribedDialogue(startMs, endMs, text)
    }
}

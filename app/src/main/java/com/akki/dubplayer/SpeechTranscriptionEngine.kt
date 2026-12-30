package com.akki.dubplayer

/**
 * Provider-neutral contract for offline and cloud speech recognition.
 *
 * Implementations receive extracted audio windows. The app owns media
 * selection, chunk planning, retries, cancellation and timeline mapping.
 */
interface SpeechTranscriptionEngine {
    val engineId: String
    val mode: DubbingMode

    suspend fun transcribe(request: SpeechTranscriptionRequest): SpeechTranscriptionResponse

    /**
     * Transcribes an ordered batch. Engines with reusable source preparation
     * can override this to prepare the shared audio once; the default keeps
     * existing providers fully compatible and reports per-request progress.
     */
    suspend fun transcribeBatch(
        requests: List<SpeechTranscriptionRequest>,
        onProgress: (completedChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): List<SpeechTranscriptionResponse> {
        require(requests.isNotEmpty()) { "Transcription batch has no audio chunks" }
        return requests.mapIndexed { index, request ->
            transcribe(request).also { onProgress(index + 1, requests.size) }
        }
    }
}

data class SpeechTranscriptionRequest(
    val audioFilePath: String,
    val languageTag: String = "en-US",
    val chunkStartMs: Long,
    val chunkEndMs: Long
) {
    init {
        require(audioFilePath.isNotBlank()) { "Audio file path is required" }
        require(languageTag.isNotBlank()) { "Language tag is required" }
        require(chunkStartMs >= 0L) { "Chunk start cannot be negative" }
        require(chunkEndMs > chunkStartMs) { "Chunk end must be after start" }
    }
}

data class SpeechTranscriptionResponse(
    val detectedLanguageTag: String?,
    val dialogue: List<TranscribedDialogue>
)

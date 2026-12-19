package com.akki.dubplayer

/**
 * Provider-neutral contract for offline and cloud speech recognition.
 *
 * Implementations receive one extracted audio window at a time. The app owns
 * media selection, chunk planning, retries, cancellation and timeline mapping.
 */
interface SpeechTranscriptionEngine {
    val engineId: String
    val mode: DubbingMode

    suspend fun transcribe(request: SpeechTranscriptionRequest): SpeechTranscriptionResponse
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

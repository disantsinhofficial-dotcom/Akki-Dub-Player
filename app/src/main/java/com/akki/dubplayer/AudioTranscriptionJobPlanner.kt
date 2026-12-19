package com.akki.dubplayer

/**
 * Converts an extracted movie audio asset into provider-neutral transcription
 * requests. Each request points at the same extracted file and describes the
 * exact chunk window; providers can seek/read only that interval.
 */
data class AudioTranscriptionJob(
    val audioFilePath: String,
    val languageTag: String,
    val durationMs: Long,
    val requests: List<SpeechTranscriptionRequest>
)

object AudioTranscriptionJobPlanner {

    fun create(
        extractedAudio: ExtractedAudio,
        languageTag: String = "en-US",
        chunkDurationMs: Long = 30_000L,
        overlapMs: Long = 1_000L
    ): AudioTranscriptionJob {
        require(extractedAudio.file.isFile) { "Extracted audio file must exist" }
        require(extractedAudio.durationMs > 0L) { "Extracted audio duration must be positive" }
        require(languageTag.isNotBlank()) { "Language tag is required" }

        val windows = AudioChunkPlanner.plan(
            durationMs = extractedAudio.durationMs,
            chunkDurationMs = chunkDurationMs,
            overlapMs = overlapMs
        )
        require(windows.isNotEmpty()) { "No audio chunks were produced" }

        val path = extractedAudio.file.absolutePath
        val requests = windows.map { window ->
            SpeechTranscriptionRequest(
                audioFilePath = path,
                languageTag = languageTag,
                chunkStartMs = window.startMs,
                chunkEndMs = window.endMs
            )
        }

        return AudioTranscriptionJob(
            audioFilePath = path,
            languageTag = languageTag,
            durationMs = extractedAudio.durationMs,
            requests = requests
        )
    }
}

package com.akki.dubplayer

/**
 * Runs the extracted-audio chunk plan through a selected recognition engine.
 *
 * Engines may batch preparation (for example, decoding shared source audio
 * once) while the pipeline retains timeline mapping and overlap de-duplication.
 */
class TranscriptionPipeline {

    suspend fun transcribe(
        job: AudioTranscriptionJob,
        engine: SpeechTranscriptionEngine,
        onProgress: (completedChunks: Int, totalChunks: Int) -> Unit = { _, _ -> }
    ): TranscriptionResult {
        require(job.requests.isNotEmpty()) { "Transcription job has no audio chunks" }
        require(job.audioFilePath.isNotBlank()) { "Transcription audio path is required" }
        require(job.requests.all { it.audioFilePath == job.audioFilePath }) {
            "Every chunk must reference the job audio file"
        }
        job.requests.forEach {
            require(it.chunkEndMs <= job.durationMs) {
                "Transcription chunk exceeds the extracted audio duration"
            }
        }

        val responses = engine.transcribeBatch(job.requests, onProgress)
        require(responses.size == job.requests.size) {
            "Transcription engine returned a different number of chunk responses"
        }

        val collected = mutableListOf<TranscribedDialogue>()
        val detectedLanguages = mutableListOf<String>()
        job.requests.zip(responses).forEachIndexed { index, (request, response) ->
            response.detectedLanguageTag
                ?.takeIf { it.isNotBlank() }
                ?.let(detectedLanguages::add)

            response.dialogue.forEach { local ->
                val absolute = TranscriptionTimeline.toAbsoluteSegment(
                    window = AudioChunkWindow(
                        index = index,
                        startMs = request.chunkStartMs,
                        endMs = request.chunkEndMs
                    ),
                    localStartMs = local.startMs,
                    localEndMs = local.endMs,
                    text = local.text,
                    confidence = local.confidence
                ) ?: return@forEach
                collected += absolute
            }
        }

        val transcript = TranscriptionSegmentDeduplicator.merge(collected)
        return TranscriptionResult(
            dialogue = transcript,
            detectedLanguageTag = detectedLanguages
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key,
            completedChunks = responses.size,
            totalChunks = job.requests.size
        )
    }
}

data class TranscriptionResult(
    val dialogue: List<TranscribedDialogue>,
    val detectedLanguageTag: String?,
    val completedChunks: Int,
    val totalChunks: Int
)

/** Removes repeated phrases returned by adjacent overlapping audio chunks. */
object TranscriptionSegmentDeduplicator {

    fun merge(
        segments: List<TranscribedDialogue>,
        startToleranceMs: Long = 1_500L
    ): List<TranscribedDialogue> {
        require(startToleranceMs >= 0L) { "Start tolerance cannot be negative" }
        val ordered = segments.sortedWith(
            compareBy<TranscribedDialogue> { it.startMs }.thenBy { it.endMs }
        )
        val merged = mutableListOf<TranscribedDialogue>()

        ordered.forEach { candidate ->
            val normalized = normalize(candidate.text)
            val duplicateIndex = merged.indexOfLast { existing ->
                normalize(existing.text) == normalized &&
                    kotlin.math.abs(existing.startMs - candidate.startMs) <= startToleranceMs &&
                    intervalsOverlap(existing, candidate)
            }

            if (duplicateIndex < 0) {
                merged += candidate
            } else {
                val existing = merged[duplicateIndex]
                val candidateConfidence = candidate.confidence ?: -1f
                val existingConfidence = existing.confidence ?: -1f
                if (candidateConfidence > existingConfidence) {
                    merged[duplicateIndex] = candidate
                }
            }
        }
        return merged.sortedBy { it.startMs }
    }

    private fun intervalsOverlap(
        first: TranscribedDialogue,
        second: TranscribedDialogue
    ): Boolean = first.startMs < second.endMs && second.startMs < first.endMs

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("\\s+"), " ")
}

package com.akki.dubplayer

/**
 * Provider-neutral contract for turning one prepared Hindi dialogue line into audio.
 * Implementations may use an on-device model or a remote TTS service.
 */
interface HindiSpeechSynthesisEngine {
    val engineId: String
    val mode: DubbingMode

    suspend fun synthesize(request: SpeechSynthesisRequest): SpeechSynthesisResponse
}

data class SpeechSynthesisRequest(
    val dialogueId: String,
    val text: String,
    val voiceProfile: HindiVoiceProfile,
    val targetLanguageTag: String = "hi-IN",
    val desiredStartMs: Long
) {
    init {
        require(dialogueId.isNotBlank()) { "Dialogue ID is required" }
        require(text.isNotBlank()) { "Hindi dialogue text is required" }
        require(targetLanguageTag.isNotBlank()) { "Target language is required" }
        require(targetLanguageTag.substringBefore('-').equals("hi", ignoreCase = true)) {
            "Speech synthesis currently supports Hindi only"
        }
        require(voiceProfile.languageTag.substringBefore('-').equals(
            targetLanguageTag.substringBefore('-'), ignoreCase = true
        )) { "Voice profile language does not match target language" }
        require(desiredStartMs >= 0L) { "Desired start time cannot be negative" }
    }
}

data class SpeechSynthesisResponse(
    val dialogueId: String,
    val audioUri: String,
    val durationMs: Long,
    val sampleRateHz: Int? = null
) {
    init {
        require(dialogueId.isNotBlank()) { "Synthesis response dialogue ID is required" }
        require(audioUri.isNotBlank()) { "Synthesis response audio URI is required" }
        require(durationMs > 0L) { "Generated audio duration must be positive" }
        require(sampleRateHz == null || sampleRateHz > 0) { "Sample rate must be positive" }
    }
}

data class SpeechSynthesisResult(
    val generated: List<SpeechSynthesisResponse>,
    val completedCount: Int,
    val totalCount: Int
)

/**
 * Synthesizes dialogue sequentially to bound memory and provider load.
 * Partial engine-owned artifacts are cleaned if synthesis fails or is cancelled.
 */
class HindiSpeechSynthesisPipeline {
    suspend fun synthesize(
        requests: List<VoiceGenerationRequest>,
        engine: HindiSpeechSynthesisEngine,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): SpeechSynthesisResult {
        require(requests.isNotEmpty()) { "There are no voice generation requests" }
        require(requests.map { it.dialogueId }.distinct().size == requests.size) {
            "Dialogue IDs must be unique"
        }
        val generated = mutableListOf<SpeechSynthesisResponse>()
        try {
            requests.forEachIndexed { index, request ->
                val response = engine.synthesize(
                    SpeechSynthesisRequest(
                        dialogueId = request.dialogueId,
                        text = request.text,
                        voiceProfile = request.voiceProfile,
                        desiredStartMs = request.startMs
                    )
                )
                require(response.dialogueId == request.dialogueId) {
                    "Speech provider returned audio for a different dialogue"
                }
                generated += response
                onProgress(index + 1, requests.size)
            }
            return SpeechSynthesisResult(generated, generated.size, requests.size)
        } catch (failure: Throwable) {
            // Preserve the original synthesis/cancellation error if cleanup also fails.
            runCatching {
                (engine as? HindiSpeechSynthesisArtifactCleaner)
                    ?.cleanupGeneratedAudio(generated.toList())
            }
            throw failure
        }
    }
}


/** Optional cleanup contract for engines that own temporary generated audio files. */
interface HindiSpeechSynthesisArtifactCleaner {
    fun cleanupGeneratedAudio(generated: List<SpeechSynthesisResponse>)
}

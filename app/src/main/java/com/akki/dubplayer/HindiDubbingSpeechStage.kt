package com.akki.dubplayer

/**
 * Connects character voice assignment output to speech synthesis and timeline alignment.
 * This stage produces audio references and a timing report; it does not render or mux a movie.
 */
class HindiDubbingSpeechStage(
    private val synthesisPipeline: HindiSpeechSynthesisPipeline = HindiSpeechSynthesisPipeline()
) {
    suspend fun generate(
        requests: List<VoiceGenerationRequest>,
        engine: HindiSpeechSynthesisEngine,
        toleranceMs: Long = 80L,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): HindiDubbingSpeechStageResult {
        require(requests.isNotEmpty()) { "There are no Hindi dialogue requests" }
        val synthesis = synthesisPipeline.synthesize(requests, engine, onProgress)
        require(synthesis.completedCount == requests.size && synthesis.totalCount == requests.size) {
            "Hindi speech synthesis did not complete every dialogue"
        }
        val alignment = SpeechAudioAlignmentPlanner.plan(
            requests = requests,
            generated = synthesis.generated,
            toleranceMs = toleranceMs
        )
        return HindiDubbingSpeechStageResult(
            synthesis = synthesis,
            alignment = alignment
        )
    }
}

data class HindiDubbingSpeechStageResult(
    val synthesis: SpeechSynthesisResult,
    val alignment: SpeechAlignmentResult
)

package com.akki.dubplayer

/** Provider-neutral contract for assigning a stable speaker identity to each dialogue segment. */
interface SpeakerDiarizationEngine {
    val engineId: String
    val mode: DubbingMode
    suspend fun identify(request: SpeakerDiarizationRequest): SpeakerDiarizationResponse
}

data class SpeakerDiarizationInput(
    val dialogueId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String
) {
    init {
        require(dialogueId.isNotBlank())
        require(startMs >= 0L && endMs > startMs)
        require(text.isNotBlank())
    }
}

data class SpeakerDiarizationRequest(
    val dialogue: List<SpeakerDiarizationInput>,
    /** Original extracted audio remains available for the duration of preparation. */
    val audioFile: java.io.File? = null
) {
    init {
        require(dialogue.isNotEmpty())
        require(dialogue.map { it.dialogueId }.distinct().size == dialogue.size)
    }
}

data class SpeakerAssignment(val dialogueId: String, val speakerId: String, val confidence: Float? = null) {
    init {
        require(dialogueId.isNotBlank() && speakerId.isNotBlank())
        require(confidence == null || confidence in 0f..1f)
    }
}

data class SpeakerDiarizationResponse(val assignments: List<SpeakerAssignment>)

data class IdentifiedSpeaker(val id: String, val displayName: String) {
    init { require(id.isNotBlank() && displayName.isNotBlank()) }
}

data class SpeakerAttributedDialogue(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val speakerId: String,
    val speakerConfidence: Float?
)

data class SpeakerDiarizationResult(
    val speakers: List<IdentifiedSpeaker>,
    val dialogue: List<SpeakerAttributedDialogue>
)

/**
 * Applies provider diarization to the existing transcript without changing its
 * wording or movie timestamps. Unknown/missing/duplicate segment assignments
 * are rejected rather than silently assigning the wrong character voice.
 */
class SpeakerDiarizationPipeline {
    suspend fun identify(
        dialogue: List<TranscribedDialogue>,
        engine: SpeakerDiarizationEngine,
        speakerNames: Map<String, String> = emptyMap(),
        audioFile: java.io.File? = null
    ): SpeakerDiarizationResult {
        require(dialogue.isNotEmpty()) { "There is no dialogue to identify" }
        require(dialogue.all { it.startMs >= 0L && it.endMs > it.startMs && it.text.isNotBlank() }) {
            "Transcript contains invalid dialogue"
        }
        val inputs = dialogue.mapIndexed { index, segment ->
            SpeakerDiarizationInput("segment-$index", segment.startMs, segment.endMs, segment.text)
        }
        val response = engine.identify(SpeakerDiarizationRequest(inputs, audioFile))
        val expectedIds = inputs.map { it.dialogueId }.toSet()
        require(response.assignments.map { it.dialogueId }.distinct().size == response.assignments.size) {
            "Speaker response contains duplicate dialogue assignments"
        }
        require(response.assignments.map { it.dialogueId }.toSet() == expectedIds) {
            "Speaker response must assign every dialogue exactly once"
        }

        val byDialogue = response.assignments.associateBy { it.dialogueId }
        val speakerIds = response.assignments.map { it.speakerId }.distinct().sorted()
        val speakers = speakerIds.mapIndexed { index, id ->
            IdentifiedSpeaker(id, speakerNames[id]?.takeIf { it.isNotBlank() } ?: "Character ${index + 1}")
        }
        val attributed = dialogue.mapIndexed { index, segment ->
            val assignment = byDialogue.getValue("segment-$index")
            SpeakerAttributedDialogue(
                id = "segment-$index",
                startMs = segment.startMs,
                endMs = segment.endMs,
                text = segment.text,
                speakerId = assignment.speakerId,
                speakerConfidence = assignment.confidence
            )
        }
        return SpeakerDiarizationResult(speakers, attributed)
    }
}

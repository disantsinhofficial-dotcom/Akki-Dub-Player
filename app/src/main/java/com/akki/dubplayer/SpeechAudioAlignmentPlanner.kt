package com.akki.dubplayer

/** One generated dialogue clip placed on the movie timeline. */
data class SpeechAudioAlignment(
    val dialogueId: String,
    val startMs: Long,
    val endMs: Long,
    val audioDurationMs: Long,
    val overlapsNextDialogue: Boolean
)

/** Result of comparing generated speech duration with the translated dialogue slot. */
data class SpeechAlignmentResult(
    val alignments: List<SpeechAudioAlignment>,
    val overlongDialogueIds: List<String>,
    val overlapDialogueIds: List<String>
)

/**
 * Computes placement metadata only. It never edits audio or claims to perform
 * time-stretching; a media renderer can use this report for later fitting.
 */
object SpeechAudioAlignmentPlanner {
    fun plan(
        requests: List<VoiceGenerationRequest>,
        generated: List<SpeechSynthesisResponse>,
        toleranceMs: Long = 80L
    ): SpeechAlignmentResult {
        require(requests.isNotEmpty()) { "There are no voice requests to align" }
        require(toleranceMs >= 0L) { "Tolerance cannot be negative" }
        require(requests.map { it.dialogueId }.distinct().size == requests.size) {
            "Voice request dialogue IDs must be unique"
        }
        require(generated.map { it.dialogueId }.distinct().size == generated.size) {
            "Generated audio dialogue IDs must be unique"
        }
        val requestById = requests.associateBy { it.dialogueId }
        require(generated.map { it.dialogueId }.toSet() == requestById.keys) {
            "Generated audio must contain exactly one clip for every voice request"
        }
        requests.forEach {
            require(it.startMs >= 0L && it.endMs > it.startMs) {
                "Voice request contains invalid dialogue timing"
            }
        }

        val ordered = requests.sortedBy { it.startMs }
        val generatedById = generated.associateBy { it.dialogueId }
        val alignments = ordered.mapIndexed { index, request ->
            val audio = generatedById.getValue(request.dialogueId)
            val nextStart = ordered.getOrNull(index + 1)?.startMs
            val audioEnd = request.startMs + audio.durationMs
            SpeechAudioAlignment(
                dialogueId = request.dialogueId,
                startMs = request.startMs,
                endMs = audioEnd,
                audioDurationMs = audio.durationMs,
                overlapsNextDialogue = nextStart != null && audioEnd > nextStart + toleranceMs
            )
        }
        val overlong = ordered.filter { request ->
            generatedById.getValue(request.dialogueId).durationMs >
                (request.endMs - request.startMs) + toleranceMs
        }.map { it.dialogueId }
        val overlaps = alignments.filter { it.overlapsNextDialogue }.map { it.dialogueId }
        return SpeechAlignmentResult(alignments, overlong, overlaps)
    }
}

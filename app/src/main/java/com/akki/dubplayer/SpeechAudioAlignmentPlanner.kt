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

        val ordered = requests.sortedWith(compareBy<VoiceGenerationRequest> { it.startMs }.thenBy { it.dialogueId })
        val generatedById = generated.associateBy { it.dialogueId }
        val alignments = ordered.mapIndexed { index, request ->
            val audio = generatedById.getValue(request.dialogueId)
            val nextStart = ordered.getOrNull(index + 1)?.startMs
            require(audio.durationMs > 0L) {
                "Generated audio duration must be positive: ${request.dialogueId}"
            }
            val audioEnd = Math.addExact(request.startMs, audio.durationMs)
            val overlapsNext = nextStart != null &&
                audioEnd > nextStart && audioEnd - nextStart > toleranceMs
            SpeechAudioAlignment(
                dialogueId = request.dialogueId,
                startMs = request.startMs,
                endMs = audioEnd,
                audioDurationMs = audio.durationMs,
                overlapsNextDialogue = overlapsNext
            )
        }
        val overlong = ordered.filter { request ->
            val generatedDuration = generatedById.getValue(request.dialogueId).durationMs
            val slotDuration = request.endMs - request.startMs
            generatedDuration > slotDuration && generatedDuration - slotDuration > toleranceMs
        }.map { it.dialogueId }
        val overlaps = alignments.filter { it.overlapsNextDialogue }.map { it.dialogueId }
        return SpeechAlignmentResult(alignments, overlong, overlaps)
    }
}

package com.akki.dubplayer

/** Playback-speed recommendation for fitting generated speech into its dialogue slot. */
data class SpeechPlaybackFit(
    val dialogueId: String,
    val sourceDurationMs: Long,
    val availableSlotMs: Long,
    val recommendedSpeed: Float,
    val fitsWithinLimits: Boolean
)

/**
 * Calculates a conservative playback-speed fit. This is planning metadata only;
 * an audio renderer must apply the speed change to the generated clip.
 */
object SpeechPlaybackFitPlanner {
    fun plan(
        requests: List<VoiceGenerationRequest>,
        generated: List<SpeechSynthesisResponse>,
        maxSpeed: Float = 1.25f
    ): List<SpeechPlaybackFit> {
        require(requests.isNotEmpty()) { "There are no voice requests" }
        require(maxSpeed >= 1f && maxSpeed.isFinite()) { "Maximum speed must be finite and at least 1.0" }
        require(requests.map { it.dialogueId }.distinct().size == requests.size) {
            "Voice request dialogue IDs must be unique"
        }
        require(generated.map { it.dialogueId }.distinct().size == generated.size) {
            "Generated audio dialogue IDs must be unique"
        }
        val byId = generated.associateBy { it.dialogueId }
        require(byId.keys == requests.map { it.dialogueId }.toSet()) {
            "Generated audio must match every voice request exactly"
        }
        val ordered = requests.sortedBy { it.startMs }
        ordered.forEach { require(it.startMs >= 0 && it.endMs > it.startMs) { "Invalid dialogue timing" } }
        return ordered.mapIndexed { index, request ->
            val nextStart = ordered.getOrNull(index + 1)?.startMs
            val slotEnd = minOf(request.endMs, nextStart ?: request.endMs)
            val slotMs = slotEnd - request.startMs
            require(slotMs > 0) { "Dialogue has no available playback slot: ${request.dialogueId}" }
            val duration = byId.getValue(request.dialogueId).durationMs
            // Never slow dialogue below normal speed; short clips simply finish early.
            val requiredSpeed = maxOf(1f, duration.toFloat() / slotMs.toFloat())
            SpeechPlaybackFit(
                dialogueId = request.dialogueId,
                sourceDurationMs = duration,
                availableSlotMs = slotMs,
                recommendedSpeed = requiredSpeed.coerceAtMost(maxSpeed),
                fitsWithinLimits = requiredSpeed <= maxSpeed
            )
        }
    }
}

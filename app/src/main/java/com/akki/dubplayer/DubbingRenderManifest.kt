package com.akki.dubplayer

/** A generated Hindi clip with all timing metadata required by a future renderer. */
data class DubbingRenderClip(
    val dialogueId: String,
    val speakerId: String,
    val audioUri: String,
    val timelineStartMs: Long,
    val sourceDurationMs: Long,
    val playbackSpeed: Float,
    val timelineEndMs: Long,
    val gain: Float
)

/**
 * Render-ready manifest for a movie dub.
 *
 * This is a validated hand-off contract, not an audio renderer. It does not
 * decode, time-stretch, mix, encode or write a media file.
 */
data class DubbingRenderManifest(
    val projectId: String,
    val sourceVideoUri: String,
    val clips: List<DubbingRenderClip>,
    val originalAudioBaseGain: Float,
    val originalAudioDuckingWindows: List<OriginalAudioDuckingWindow>
)

/** Combines synthesis, alignment, speed-fit and mix planning into one render manifest. */
object DubbingRenderManifestBuilder {
    fun build(
        project: DubbingProject,
        requests: List<VoiceGenerationRequest>,
        generated: List<SpeechSynthesisResponse>,
        settings: DubbingMixSettings = DubbingMixSettings(),
        maxSpeechSpeed: Float = 1.25f
    ): DubbingRenderManifest {
        require(project.id.isNotBlank()) { "Dubbing project ID is required" }
        require(project.sourceVideoUri.isNotBlank()) { "Source video URI is required" }
        require(requests.isNotEmpty()) { "There are no dialogue requests to render" }
        val speakerIds = project.speakers.map { it.id }.toSet()
        requests.forEach { request ->
            require(request.speakerId in speakerIds) {
                "Dialogue ${request.dialogueId} references an unknown project speaker"
            }
        }

        val generatedById = generated.associateBy { it.dialogueId }
        require(generatedById.size == generated.size) { "Generated dialogue IDs must be unique" }
        require(generatedById.keys == requests.map { it.dialogueId }.toSet()) {
            "Generated audio must match every requested dialogue exactly"
        }

        val fitById = SpeechPlaybackFitPlanner.plan(
            requests = requests,
            generated = generated,
            maxSpeed = maxSpeechSpeed
        ).associateBy { it.dialogueId }
        val responseById = generated.associateBy { it.dialogueId }

        val clips = requests.map { request ->
            val response = responseById.getValue(request.dialogueId)
            val fit = fitById.getValue(request.dialogueId)
            require(fit.fitsWithinLimits) {
                "Dialogue ${request.dialogueId} exceeds the maximum playback speed of $maxSpeechSpeed"
            }
            require(response.audioUri.isNotBlank() && response.durationMs > 0L) {
                "Generated audio is invalid for dialogue: ${request.dialogueId}"
            }
            val effectiveDuration = kotlin.math.ceil(
                response.durationMs.toDouble() / fit.recommendedSpeed.toDouble()
            ).toLong()
            require(effectiveDuration > 0L) { "Dialogue clip duration is invalid" }
            DubbingRenderClip(
                dialogueId = request.dialogueId,
                speakerId = request.speakerId,
                audioUri = response.audioUri,
                timelineStartMs = request.startMs,
                sourceDurationMs = response.durationMs,
                playbackSpeed = fit.recommendedSpeed,
                timelineEndMs = Math.addExact(request.startMs, effectiveDuration),
                gain = settings.hindiDialogueGain
            )
        }.sortedWith(compareBy<DubbingRenderClip> { it.timelineStartMs }.thenBy { it.dialogueId })

        val mixAlignments = clips.map { clip ->
            SpeechAudioAlignment(
                dialogueId = clip.dialogueId,
                startMs = clip.timelineStartMs,
                endMs = clip.timelineEndMs,
                audioDurationMs = clip.timelineEndMs - clip.timelineStartMs,
                overlapsNextDialogue = false
            )
        }
        val mixPlan = DubbingMixPlanner.plan(mixAlignments, settings)
        return DubbingRenderManifest(
            projectId = project.id,
            sourceVideoUri = project.sourceVideoUri,
            clips = clips,
            originalAudioBaseGain = mixPlan.originalAudioBaseGain,
            originalAudioDuckingWindows = mixPlan.originalAudioDuckingWindows
        )
    }
}

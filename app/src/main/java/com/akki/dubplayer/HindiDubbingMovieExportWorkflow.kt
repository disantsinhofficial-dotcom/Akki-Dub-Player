package com.akki.dubplayer

import android.content.Context

/**
 * Coordinates the existing Hindi speech stage, render-manifest builder and
 * URI-based MP4 exporter. It owns no TTS, mixer, encoder or muxer implementation.
 */
class HindiDubbingMovieExportWorkflow(
    private val speechStage: HindiDubbingSpeechStage = HindiDubbingSpeechStage(),
    private val exportPipeline: DubbingExportPipeline = DubbingExportPipeline()
) {
    /**
     * Generates Hindi dialogue, builds the validated render manifest, then
     * streams decoded source/dialogue audio through the existing MP4 export path.
     */
    suspend fun generateAndExport(
        context: Context,
        project: DubbingProject,
        requests: List<VoiceGenerationRequest>,
        engine: HindiSpeechSynthesisEngine,
        exportRequest: DubbingExportRequest,
        settings: DubbingMixSettings = DubbingMixSettings(),
        maxSpeechSpeed: Float = 1.25f,
        chunkFrames: Int = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): HindiDubbingMovieExportResult {
        require(project.sourceVideoUri == exportRequest.sourceVideoUri) {
            "Project and export request must reference the same source video."
        }
        val speech = speechStage.generate(
            requests = requests,
            engine = engine,
            onProgress = onProgress
        )
        val manifest = buildRenderManifest(
            project = project,
            requests = requests,
            speech = speech,
            settings = settings,
            maxSpeechSpeed = maxSpeechSpeed
        )
        val exported = exportPipeline.exportFromUris(
            context = context,
            request = exportRequest,
            manifest = manifest,
            chunkFrames = chunkFrames
        )
        return HindiDubbingMovieExportResult(speech, manifest, exported)
    }

    /**
     * Testable hand-off from completed speech generation to the existing manifest builder.
     * This performs validation only; no media files are decoded or rendered here.
     */
    fun buildRenderManifest(
        project: DubbingProject,
        requests: List<VoiceGenerationRequest>,
        speech: HindiDubbingSpeechStageResult,
        settings: DubbingMixSettings = DubbingMixSettings(),
        maxSpeechSpeed: Float = 1.25f
    ): DubbingRenderManifest {
        require(project.targetLanguageTag.substringBefore('-').equals("hi", ignoreCase = true)) {
            "The movie export workflow currently supports Hindi dubbing only."
        }
        require(requests.isNotEmpty()) { "There are no dialogue requests to export." }
        require(requests.map { it.dialogueId }.distinct().size == requests.size) {
            "Dialogue request IDs must be unique."
        }
        require(requests.all { request -> project.speakers.any { it.id == request.speakerId } }) {
            "Every dialogue request must reference a speaker in the dubbing project."
        }
        require(speech.synthesis.completedCount == requests.size &&
            speech.synthesis.totalCount == requests.size &&
            speech.synthesis.generated.size == requests.size) {
            "Hindi speech synthesis must complete every requested dialogue before export."
        }
        return DubbingRenderManifestBuilder.build(
            project = project,
            requests = requests,
            generated = speech.synthesis.generated,
            settings = settings,
            maxSpeechSpeed = maxSpeechSpeed
        )
    }
}

data class HindiDubbingMovieExportResult(
    val speech: HindiDubbingSpeechStageResult,
    val manifest: DubbingRenderManifest,
    val export: DubbingExportResult
)

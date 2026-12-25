package com.akki.dubplayer

import android.content.Context

/**
 * Coordinates the existing Hindi speech stage, render-manifest builder and
 * URI-based MP4 exporter. It owns no TTS, mixer, encoder or muxer implementation.
 */
class HindiDubbingMovieExportWorkflow(
    private val speechStage: HindiDubbingSpeechStage = HindiDubbingSpeechStage(),
    private val exportPipeline: DubbingExportPipeline = DubbingExportPipeline(),
    private val preparationPipeline: HindiDubbingPreparationPipeline = HindiDubbingPreparationPipeline()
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
     * Complete orchestration entry point: prepares English dialogue, assigns Hindi
     * character voices, synthesizes and aligns speech, then exports the dubbed MP4.
     * Provider implementations and writable document URIs are supplied by the caller.
     */
    suspend fun prepareGenerateAndExport(
        context: Context,
        sourceVideoUri: android.net.Uri,
        project: DubbingProject,
        transcriptionEngine: SpeechTranscriptionEngine,
        diarizationEngine: SpeakerDiarizationEngine,
        translationEngine: DialogueTranslationEngine,
        voiceProfilesBySpeakerId: Map<String, HindiVoiceProfile>,
        synthesisEngine: HindiSpeechSynthesisEngine,
        exportRequest: DubbingExportRequest,
        sourceLanguageTag: String = "en-US",
        settings: DubbingMixSettings = DubbingMixSettings(),
        maxSpeechSpeed: Float = 1.25f,
        chunkFrames: Int = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES,
        onPreparationProgress: (HindiDubbingPreparationStage, Int, Int) -> Unit = { _, _, _ -> },
        onSpeechProgress: (Int, Int) -> Unit = { _, _ -> }
    ): HindiDubbingCompleteWorkflowResult {
        val selectedSource = sourceVideoUri.toString()
        require(project.sourceVideoUri == selectedSource) {
            "Project and selected video must reference the same source."
        }
        require(exportRequest.sourceVideoUri == selectedSource) {
            "Export request and selected video must reference the same source."
        }
        val prepared = preparationPipeline.prepare(
            context = context,
            sourceVideoUri = sourceVideoUri,
            project = project,
            transcriptionEngine = transcriptionEngine,
            diarizationEngine = diarizationEngine,
            translationEngine = translationEngine,
            voiceProfilesBySpeakerId = voiceProfilesBySpeakerId,
            sourceLanguageTag = sourceLanguageTag,
            onProgress = onPreparationProgress
        )
        val exported = generateAndExport(
            context = context,
            project = prepared.project,
            requests = prepared.voiceRequests,
            engine = synthesisEngine,
            exportRequest = exportRequest,
            settings = settings,
            maxSpeechSpeed = maxSpeechSpeed,
            chunkFrames = chunkFrames,
            onProgress = onSpeechProgress
        )
        return HindiDubbingCompleteWorkflowResult(prepared, exported)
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

/** Result of the complete preparation-to-MP4 workflow. */
data class HindiDubbingCompleteWorkflowResult(
    val preparation: HindiDubbingPreparationResult,
    val movieExport: HindiDubbingMovieExportResult
)

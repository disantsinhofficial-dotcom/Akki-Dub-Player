package com.akki.dubplayer

import android.content.Context

/** Overall stages exposed to a movie-dubbing progress UI. */
enum class HindiDubbingWorkflowStage {
    EXTRACTING_AUDIO,
    TRANSCRIBING,
    IDENTIFYING_SPEAKERS,
    TRANSLATING,
    ASSIGNING_VOICES,
    GENERATING_HINDI_SPEECH,
    EXPORTING_MP4,
    COMPLETED
}

/**
 * Coordinates the existing Hindi speech stage, render-manifest builder and
 * URI-based MP4 exporter. It owns no TTS, mixer, encoder or muxer implementation.
 */
class HindiDubbingMovieExportWorkflow(
    private val speechStage: HindiDubbingSpeechStage = HindiDubbingSpeechStage(),
    private val exportPipeline: DubbingExportPipeline = DubbingExportPipeline(),
    private val preparationPipeline: HindiDubbingPreparationPipeline = HindiDubbingPreparationPipeline(),
    private val offlineSpeakerEngineProvider: OfflineSpeakerDiarizationEngineProvider =
        OfflineSpeakerDiarizationEngineProvider()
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
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
        onExportStarting: () -> Unit = {},
        onExportCompleted: () -> Unit = {}
    ): HindiDubbingMovieExportResult {
        require(project.sourceVideoUri == exportRequest.sourceVideoUri) {
            "Project and export request must reference the same source video."
        }
        val speech = speechStage.generate(
            requests = requests,
            engine = engine,
            onProgress = onProgress
        )
        try {
            val manifest = buildRenderManifest(
                project = project,
                requests = requests,
                speech = speech,
                settings = settings,
                maxSpeechSpeed = maxSpeechSpeed
            )
            val exported = exportWithProgress(
                onStarting = onExportStarting,
                onCompleted = onExportCompleted
            ) {
                exportPipeline.exportFromUris(
                    context = context,
                    request = exportRequest,
                    manifest = manifest,
                    chunkFrames = chunkFrames
                )
            }
            return HindiDubbingMovieExportResult(speech, manifest, exported)
        } finally {
            (engine as? HindiSpeechSynthesisArtifactCleaner)
                ?.cleanupGeneratedAudio(speech.synthesis.generated)
        }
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
        diarizationEngine: SpeakerDiarizationEngine? = null,
        translationEngine: DialogueTranslationEngine,
        voiceProfilesBySpeakerId: Map<String, HindiVoiceProfile>,
        synthesisEngine: HindiSpeechSynthesisEngine,
        exportRequest: DubbingExportRequest,
        sourceLanguageTag: String = "en-US",
        settings: DubbingMixSettings = DubbingMixSettings(),
        maxSpeechSpeed: Float = 1.25f,
        chunkFrames: Int = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES,
        onPreparationProgress: (HindiDubbingPreparationStage, Int, Int) -> Unit = { _, _, _ -> },
        onSpeechProgress: (Int, Int) -> Unit = { _, _ -> },
        onWorkflowProgress: (HindiDubbingWorkflowStage, Int, Int) -> Unit = { _, _, _ -> }
    ): HindiDubbingCompleteWorkflowResult {
        val selectedSource = sourceVideoUri.toString()
        require(project.sourceVideoUri == selectedSource) {
            "Project and selected video must reference the same source."
        }
        require(exportRequest.sourceVideoUri == selectedSource) {
            "Export request and selected video must reference the same source."
        }
        val selectedDiarizationEngine = diarizationEngine ?: run {
            require(project.mode == DubbingMode.OFFLINE) {
                "Cloud dubbing requires an explicitly configured cloud speaker-identification engine."
            }
            offlineSpeakerEngineProvider.create(context)
        }
        val prepared = preparationPipeline.prepare(
            context = context,
            sourceVideoUri = sourceVideoUri,
            project = project,
            transcriptionEngine = transcriptionEngine,
            diarizationEngine = selectedDiarizationEngine,
            translationEngine = translationEngine,
            voiceProfilesBySpeakerId = voiceProfilesBySpeakerId,
            sourceLanguageTag = sourceLanguageTag,
            onProgress = { stage, completed, total ->
                onPreparationProgress(stage, completed, total)
                onWorkflowProgress(stage.toWorkflowStage(), completed, total)
            }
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
            onProgress = { completed, total ->
                onSpeechProgress(completed, total)
                onWorkflowProgress(HindiDubbingWorkflowStage.GENERATING_HINDI_SPEECH, completed, total)
            },
            onExportStarting = { onWorkflowProgress(HindiDubbingWorkflowStage.EXPORTING_MP4, 0, 1) },
            onExportCompleted = {
                onWorkflowProgress(HindiDubbingWorkflowStage.EXPORTING_MP4, 1, 1)
                onWorkflowProgress(HindiDubbingWorkflowStage.COMPLETED, 1, 1)
            }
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

/**
 * Emits export lifecycle callbacks only around a successful export operation.
 * Completion is deliberately not reported when export throws or is cancelled.
 */
internal suspend fun <T> exportWithProgress(
    onStarting: () -> Unit,
    onCompleted: () -> Unit,
    export: suspend () -> T
): T {
    onStarting()
    val result = export()
    onCompleted()
    return result
}

private fun HindiDubbingPreparationStage.toWorkflowStage(): HindiDubbingWorkflowStage = when (this) {
    HindiDubbingPreparationStage.EXTRACTING_AUDIO -> HindiDubbingWorkflowStage.EXTRACTING_AUDIO
    HindiDubbingPreparationStage.TRANSCRIBING -> HindiDubbingWorkflowStage.TRANSCRIBING
    HindiDubbingPreparationStage.IDENTIFYING_SPEAKERS -> HindiDubbingWorkflowStage.IDENTIFYING_SPEAKERS
    HindiDubbingPreparationStage.TRANSLATING -> HindiDubbingWorkflowStage.TRANSLATING
    HindiDubbingPreparationStage.PREPARING_VOICES -> HindiDubbingWorkflowStage.ASSIGNING_VOICES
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

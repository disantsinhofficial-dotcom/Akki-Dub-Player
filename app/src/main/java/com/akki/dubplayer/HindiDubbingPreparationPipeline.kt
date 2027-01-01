package com.akki.dubplayer

import android.content.Context
import android.net.Uri
import java.io.File

/** Ordered stages emitted while preparing a movie for Hindi voice generation. */
enum class HindiDubbingPreparationStage {
    EXTRACTING_AUDIO,
    TRANSCRIBING,
    IDENTIFYING_SPEAKERS,
    TRANSLATING,
    PREPARING_VOICES
}

/** Coordinates analysis and the later, user-driven character voice assignment. */
class HindiDubbingPreparationPipeline(
    private val extractAudio: suspend (Context, Uri) -> ExtractedAudio = { context, uri ->
        MovieAudioExtractor().extract(context, uri)
    },
    private val transcriptionPipeline: TranscriptionPipeline = TranscriptionPipeline(),
    private val diarizationPipeline: SpeakerDiarizationPipeline = SpeakerDiarizationPipeline(),
    private val translationPipeline: DialogueTranslationPipeline = DialogueTranslationPipeline(),
    private val voiceAssignmentPipeline: SpeakerVoiceAssignmentPipeline = SpeakerVoiceAssignmentPipeline()
) {
    suspend fun analyze(
        context: Context,
        sourceVideoUri: Uri,
        project: DubbingProject,
        transcriptionEngine: SpeechTranscriptionEngine,
        diarizationEngine: SpeakerDiarizationEngine,
        translationEngine: DialogueTranslationEngine,
        sourceLanguageTag: String = "en-US",
        onProgress: (stage: HindiDubbingPreparationStage, completed: Int, total: Int) -> Unit =
            { _, _, _ -> }
    ): HindiDubbingAnalysisResult {
        require(project.sourceVideoUri == sourceVideoUri.toString()) {
            "Project and selected video must reference the same source."
        }
        require(project.targetLanguageTag.substringBefore('-').equals("hi", ignoreCase = true)) {
            "This preparation pipeline currently supports Hindi only."
        }
        require(sourceLanguageTag.isNotBlank()) { "Source language is required." }

        var extracted: ExtractedAudio? = null
        try {
            onProgress(HindiDubbingPreparationStage.EXTRACTING_AUDIO, 0, 1)
            extracted = extractAudio(context, sourceVideoUri)
            onProgress(HindiDubbingPreparationStage.EXTRACTING_AUDIO, 1, 1)

            val job = AudioTranscriptionJobPlanner.create(
                extractedAudio = extracted,
                languageTag = sourceLanguageTag
            )
            val transcription = transcriptionPipeline.transcribe(
                job = job,
                engine = transcriptionEngine
            ) { completed, total ->
                onProgress(HindiDubbingPreparationStage.TRANSCRIBING, completed, total)
            }
            require(transcription.dialogue.isNotEmpty()) {
                "Speech recognition did not detect any usable dialogue."
            }

            val diarization = diarizationPipeline.identify(
                dialogue = transcription.dialogue,
                engine = diarizationEngine,
                speakerNames = project.speakers.associate { it.id to it.displayName },
                audioFile = extracted.file
            )
            onProgress(
                HindiDubbingPreparationStage.IDENTIFYING_SPEAKERS,
                diarization.dialogue.size,
                diarization.dialogue.size
            )

            val detectedSourceLanguage = transcription.detectedLanguageTag
                ?.takeIf { it.isNotBlank() }
                ?: sourceLanguageTag
            val translation = translationPipeline.translate(
                dialogue = transcription.dialogue,
                engine = translationEngine,
                sourceLanguageTag = detectedSourceLanguage,
                targetLanguageTag = project.targetLanguageTag
            ) { completed, total ->
                onProgress(HindiDubbingPreparationStage.TRANSLATING, completed, total)
            }

            val attributionById = diarization.dialogue.associateBy { it.id }
            val updatedSegments = translation.dialogue.map { line ->
                val attribution = attributionById[line.id]
                    ?: throw IllegalStateException("Speaker attribution is missing for ${line.id}.")
                DialogueSegment(
                    id = line.id,
                    startMs = line.startMs,
                    endMs = line.endMs,
                    sourceText = line.sourceText,
                    translatedText = line.translatedText,
                    speakerId = attribution.speakerId,
                    stage = DialogueStage.TRANSLATED
                )
            }
            val analysisProject = project.copy(
                speakers = diarization.speakers.map { detected ->
                    project.speakers.firstOrNull { it.id == detected.id }
                        ?: DubbingSpeaker(detected.id, detected.displayName)
                },
                segments = updatedSegments
            )
            return HindiDubbingAnalysisResult(transcription, diarization, translation, analysisProject)
        } finally {
            extracted?.file?.let { file ->
                if (file.exists()) file.delete()
            }
        }
    }

    fun assignVoices(
        analysis: HindiDubbingAnalysisResult,
        voiceProfilesBySpeakerId: Map<String, HindiVoiceProfile>,
        onProgress: (stage: HindiDubbingPreparationStage, completed: Int, total: Int) -> Unit =
            { _, _, _ -> }
    ): HindiDubbingPreparationResult {
        val transcription = analysis.transcription
        val diarization = analysis.diarization
        val translation = analysis.translation
        val project = analysis.project
        val detectedSpeakerIds = diarization.speakers.map { it.id }.toSet()
        require(voiceProfilesBySpeakerId.keys.containsAll(detectedSpeakerIds)) {
            "Choose a Hindi voice profile for every detected character before generating speech."
        }
        require(voiceProfilesBySpeakerId.values.all {
            it.languageTag.substringBefore('-').equals("hi", ignoreCase = true)
        }) {
            "Every selected voice profile must support Hindi."
        }

        val existingSpeakers = project.speakers.associateBy { it.id }
        val configuredSpeakers = diarization.speakers.map { detected ->
            val voice = voiceProfilesBySpeakerId.getValue(detected.id)
            val existing = existingSpeakers[detected.id]
            if (existing == null) {
                DubbingSpeaker(
                    id = detected.id,
                    displayName = detected.displayName,
                    voiceId = voice.id
                )
            } else {
                existing.copy(voiceId = voice.id)
            }
        }
        val speakerByDialogueId = diarization.dialogue.associate {
            it.id to it.speakerId
        }
        val requests = voiceAssignmentPipeline.prepare(
            dialogue = translation.dialogue,
            speakers = configuredSpeakers,
            availableVoices = voiceProfilesBySpeakerId.values.distinctBy { it.id },
            speakerByDialogueId = speakerByDialogueId,
            targetLanguageTag = project.targetLanguageTag
        )
        onProgress(
            HindiDubbingPreparationStage.PREPARING_VOICES,
            requests.size,
            requests.size
        )

        val attributionById = diarization.dialogue.associateBy { it.id }
        val updatedSegments = translation.dialogue.map { line ->
            val attribution = attributionById[line.id]
                ?: throw IllegalStateException("Speaker attribution is missing for ${line.id}.")
            DialogueSegment(
                id = line.id,
                startMs = line.startMs,
                endMs = line.endMs,
                sourceText = line.sourceText,
                translatedText = line.translatedText,
                speakerId = attribution.speakerId,
                stage = DialogueStage.TRANSLATED
            )
        }
        val preparedProject = project.copy(
            speakers = configuredSpeakers,
            segments = updatedSegments
        )

        return HindiDubbingPreparationResult(
            transcription = transcription,
            diarization = diarization,
            translation = translation,
            project = preparedProject,
            voiceRequests = requests
        )
    }

    suspend fun prepare(
        context: Context,
        sourceVideoUri: Uri,
        project: DubbingProject,
        transcriptionEngine: SpeechTranscriptionEngine,
        diarizationEngine: SpeakerDiarizationEngine,
        translationEngine: DialogueTranslationEngine,
        voiceProfilesBySpeakerId: Map<String, HindiVoiceProfile>,
        sourceLanguageTag: String = "en-US",
        onProgress: (stage: HindiDubbingPreparationStage, completed: Int, total: Int) -> Unit =
            { _, _, _ -> }
    ): HindiDubbingPreparationResult {
        val analysis = analyze(
            context = context,
            sourceVideoUri = sourceVideoUri,
            project = project,
            transcriptionEngine = transcriptionEngine,
            diarizationEngine = diarizationEngine,
            translationEngine = translationEngine,
            sourceLanguageTag = sourceLanguageTag,
            onProgress = onProgress
        )
        return assignVoices(analysis, voiceProfilesBySpeakerId, onProgress)
    }
}

data class HindiDubbingAnalysisResult(
    val transcription: TranscriptionResult,
    val diarization: SpeakerDiarizationResult,
    val translation: DialogueTranslationResult,
    val project: DubbingProject
)

data class HindiDubbingPreparationResult(
    val transcription: TranscriptionResult,
    val diarization: SpeakerDiarizationResult,
    val translation: DialogueTranslationResult,
    val project: DubbingProject,
    val voiceRequests: List<VoiceGenerationRequest>
)

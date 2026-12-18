package com.akki.dubplayer

/**
 * Domain model for one movie's AI dubbing workflow.
 *
 * This layer deliberately contains no cloud SDK or speech engine dependency so the
 * same project can be processed by offline and cloud pipeline implementations.
 */
enum class DubbingMode { OFFLINE, CLOUD }

enum class DialogueStage {
    DETECTED,
    TRANSCRIBED,
    TRANSLATED,
    VOICE_GENERATED,
    ALIGNED
}

enum class SpeakerVoiceSource { BUILT_IN, CONSENTED_CLONE }

data class DubbingSpeaker(
    val id: String,
    val displayName: String,
    val voiceId: String? = null,
    val voiceSource: SpeakerVoiceSource = SpeakerVoiceSource.BUILT_IN,
    val cloningConsentGranted: Boolean = false
)

data class DialogueSegment(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val sourceText: String = "",
    val translatedText: String = "",
    val speakerId: String? = null,
    val generatedAudioUri: String? = null,
    val stage: DialogueStage = DialogueStage.DETECTED
)

data class DubbingProject(
    val id: String,
    val sourceVideoUri: String,
    val targetLanguageTag: String = "hi-IN",
    val mode: DubbingMode = DubbingMode.CLOUD,
    val speakers: List<DubbingSpeaker> = emptyList(),
    val segments: List<DialogueSegment> = emptyList()
)

enum class DubbingProjectIssue {
    EMPTY_PROJECT_ID,
    EMPTY_SOURCE_URI,
    EMPTY_TARGET_LANGUAGE,
    EMPTY_SPEAKER_ID,
    EMPTY_SPEAKER_NAME,
    DUPLICATE_SPEAKER_ID,
    EMPTY_CLONED_VOICE_ID,
    CLONING_WITHOUT_CONSENT,
    EMPTY_SEGMENT_ID,
    DUPLICATE_SEGMENT_ID,
    INVALID_SEGMENT_TIMING,
    UNKNOWN_SPEAKER,
    TRANSCRIPT_REQUIRED,
    TRANSLATION_REQUIRED,
    GENERATED_VOICE_REQUIRED,
    ALIGNMENT_REQUIRES_GENERATED_VOICE
}

/** Pure validation shared by local processing, cloud processing and project import. */
object DubbingProjectValidator {
    fun validate(project: DubbingProject): List<DubbingProjectIssue> {
        val issues = linkedSetOf<DubbingProjectIssue>()
        if (project.id.isBlank()) issues += DubbingProjectIssue.EMPTY_PROJECT_ID
        if (project.sourceVideoUri.isBlank()) issues += DubbingProjectIssue.EMPTY_SOURCE_URI
        if (project.targetLanguageTag.isBlank()) issues += DubbingProjectIssue.EMPTY_TARGET_LANGUAGE

        val speakerIds = mutableSetOf<String>()
        project.speakers.forEach { speaker ->
            if (speaker.id.isBlank()) issues += DubbingProjectIssue.EMPTY_SPEAKER_ID
            if (speaker.displayName.isBlank()) issues += DubbingProjectIssue.EMPTY_SPEAKER_NAME
            if (!speakerIds.add(speaker.id)) issues += DubbingProjectIssue.DUPLICATE_SPEAKER_ID
            if (speaker.voiceSource == SpeakerVoiceSource.CONSENTED_CLONE) {
                if (speaker.voiceId.isNullOrBlank()) issues += DubbingProjectIssue.EMPTY_CLONED_VOICE_ID
                if (!speaker.cloningConsentGranted) issues += DubbingProjectIssue.CLONING_WITHOUT_CONSENT
            }
        }

        val segmentIds = mutableSetOf<String>()
        project.segments.forEach { segment ->
            if (segment.id.isBlank()) issues += DubbingProjectIssue.EMPTY_SEGMENT_ID
            if (!segmentIds.add(segment.id)) issues += DubbingProjectIssue.DUPLICATE_SEGMENT_ID
            if (segment.startMs < 0L || segment.endMs <= segment.startMs) {
                issues += DubbingProjectIssue.INVALID_SEGMENT_TIMING
            }
            if (segment.speakerId != null && segment.speakerId !in speakerIds) {
                issues += DubbingProjectIssue.UNKNOWN_SPEAKER
            }
            if (segment.stage != DialogueStage.DETECTED && segment.sourceText.isBlank()) {
                issues += DubbingProjectIssue.TRANSCRIPT_REQUIRED
            }
            if (segment.stage.ordinal >= DialogueStage.TRANSLATED.ordinal &&
                segment.translatedText.isBlank()) {
                issues += DubbingProjectIssue.TRANSLATION_REQUIRED
            }
            if (segment.stage.ordinal >= DialogueStage.VOICE_GENERATED.ordinal &&
                segment.generatedAudioUri.isNullOrBlank()) {
                issues += DubbingProjectIssue.GENERATED_VOICE_REQUIRED
            }
            if (segment.stage == DialogueStage.ALIGNED &&
                segment.generatedAudioUri.isNullOrBlank()) {
                issues += DubbingProjectIssue.ALIGNMENT_REQUIRES_GENERATED_VOICE
            }
        }
        return issues.toList()
    }

    fun isValid(project: DubbingProject): Boolean = validate(project).isEmpty()
}

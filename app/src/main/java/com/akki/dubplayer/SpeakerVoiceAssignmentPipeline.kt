package com.akki.dubplayer

/** A provider catalogue entry that can synthesize speech in Hindi. */
data class HindiVoiceProfile(
    val id: String,
    val providerId: String,
    val languageTag: String,
    val style: String = "neutral"
) {
    init {
        require(id.isNotBlank()) { "Voice profile ID is required" }
        require(providerId.isNotBlank()) { "Voice provider ID is required" }
        require(languageTag.isNotBlank()) { "Voice language tag is required" }
        require(style.isNotBlank()) { "Voice style is required" }
    }
}

/** One translated line ready to be sent to a TTS provider. */
data class VoiceGenerationRequest(
    val dialogueId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val speakerId: String,
    val voiceProfile: HindiVoiceProfile
)

/**
 * Resolves each identified character's explicitly selected voice profile.
 *
 * DubbingSpeaker.voiceId stores the selected profile ID. This layer only
 * prepares provider-neutral TTS requests; it does not synthesize audio.
 */
class SpeakerVoiceAssignmentPipeline {
    fun prepare(
        dialogue: List<TranslatedDialogue>,
        speakers: List<DubbingSpeaker>,
        availableVoices: List<HindiVoiceProfile>,
        targetLanguageTag: String = "hi-IN"
    ): List<VoiceGenerationRequest> {
        require(dialogue.isNotEmpty()) { "There is no translated dialogue" }
        require(targetLanguageTag.isNotBlank()) { "Target language is required" }
        require(targetLanguageTag.substringBefore('-').equals("hi", ignoreCase = true)) {
            "This voice assignment pipeline currently supports Hindi only"
        }
        require(speakers.isNotEmpty()) { "There are no identified speakers" }
        require(speakers.map { it.id }.distinct().size == speakers.size) {
            "Speaker IDs must be unique"
        }
        require(availableVoices.map { it.id }.distinct().size == availableVoices.size) {
            "Voice profile IDs must be unique"
        }

        val speakersById = speakers.associateBy { it.id }
        val voicesById = availableVoices.associateBy { it.id }
        val resolvedVoices = speakers.associate { speaker ->
            require(speaker.id.isNotBlank()) { "Speaker ID is required" }
            require(speaker.displayName.isNotBlank()) { "Speaker name is required" }
            if (speaker.voiceSource == SpeakerVoiceSource.CONSENTED_CLONE) {
                require(speaker.cloningConsentGranted) {
                    "Voice cloning requires explicit consent"
                }
            }
            val voiceId = speaker.voiceId?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("No voice profile selected for ${speaker.displayName}")
            val voice = voicesById[voiceId]
                ?: throw IllegalArgumentException("Selected voice profile is unavailable: $voiceId")
            require(voice.languageTag.substringBefore('-').equals(
                targetLanguageTag.substringBefore('-'), ignoreCase = true
            )) { "Voice profile $voiceId does not support $targetLanguageTag" }
            speaker.id to voice
        }

        require(dialogue.map { it.id }.distinct().size == dialogue.size) {
            "Dialogue IDs must be unique"
        }
        return dialogue.map { line ->
            require(line.id.isNotBlank() && line.startMs >= 0L && line.endMs > line.startMs) {
                "Dialogue contains invalid ID or timing"
            }
            require(line.translatedText.isNotBlank()) { "Translated dialogue cannot be empty" }
            val speakerId = lineSpeakerId(line)
            require(speakersById.containsKey(speakerId)) {
                "Dialogue references an unknown speaker: $speakerId"
            }
            VoiceGenerationRequest(
                dialogueId = line.id,
                startMs = line.startMs,
                endMs = line.endMs,
                text = line.translatedText,
                speakerId = speakerId,
                voiceProfile = resolvedVoices.getValue(speakerId)
            )
        }
    }

    private fun lineSpeakerId(line: TranslatedDialogue): String =
        line.speakerId ?: throw IllegalArgumentException(
            "Dialogue ${line.id} has no identified speaker"
        )
}

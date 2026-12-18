package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DubbingProjectValidatorTest {
    private fun validProject() = DubbingProject(
        id = "movie-1",
        sourceVideoUri = "content://movie/1",
        speakers = listOf(DubbingSpeaker(id = "speaker-1", displayName = "Character 1")),
        segments = listOf(
            DialogueSegment(
                id = "line-1",
                startMs = 1200,
                endMs = 2450,
                sourceText = "Hello there.",
                speakerId = "speaker-1",
                stage = DialogueStage.TRANSCRIBED
            )
        )
    )

    @Test fun acceptsValidTranscribedProject() {
        assertTrue(DubbingProjectValidator.validate(validProject()).isEmpty())
    }

    @Test fun rejectsInvalidTimingAndUnknownSpeaker() {
        val project = validProject().copy(
            segments = listOf(
                DialogueSegment("line-1", 900, 800, sourceText = "Hello", speakerId = "missing")
            )
        )
        val issues = DubbingProjectValidator.validate(project)
        assertTrue(DubbingProjectIssue.INVALID_SEGMENT_TIMING in issues)
        assertTrue(DubbingProjectIssue.UNKNOWN_SPEAKER in issues)
    }

    @Test fun rejectsTranslationStagesWithoutRequiredText() {
        val project = validProject().copy(
            segments = listOf(DialogueSegment(
                id = "line-1", startMs = 0, endMs = 1000,
                sourceText = "Good morning", stage = DialogueStage.TRANSLATED
            ))
        )
        assertTrue(DubbingProjectIssue.TRANSLATION_REQUIRED in DubbingProjectValidator.validate(project))
    }

    @Test fun voiceCloningRequiresExplicitConsentAndVoiceProfile() {
        val project = validProject().copy(
            speakers = listOf(DubbingSpeaker(
                id = "speaker-1",
                displayName = "Character 1",
                voiceSource = SpeakerVoiceSource.CONSENTED_CLONE
            ))
        )
        val issues = DubbingProjectValidator.validate(project)
        assertTrue(DubbingProjectIssue.CLONING_WITHOUT_CONSENT in issues)
        assertTrue(DubbingProjectIssue.EMPTY_CLONED_VOICE_ID in issues)
    }

    @Test fun reportsDuplicateSpeakerAndSegmentIds() {
        val base = validProject()
        val project = base.copy(
            speakers = base.speakers + base.speakers,
            segments = base.segments + base.segments
        )
        val issues = DubbingProjectValidator.validate(project)
        assertTrue(DubbingProjectIssue.DUPLICATE_SPEAKER_ID in issues)
        assertTrue(DubbingProjectIssue.DUPLICATE_SEGMENT_ID in issues)
    }

    @Test fun generatedAndAlignedStagesRequireAnAudioAsset() {
        val segment = DialogueSegment(
            id = "line-2", startMs = 3000, endMs = 4000,
            sourceText = "I am here.", translatedText = "मैं यहाँ हूँ।",
            speakerId = "speaker-1", generatedAudioUri = "file:///cache/line-2.wav", stage = DialogueStage.ALIGNED
        )
        val project = validProject().copy(segments = listOf(segment))
        val issues = DubbingProjectValidator.validate(project)
        assertTrue(DubbingProjectIssue.GENERATED_VOICE_REQUIRED in issues)
        assertTrue(DubbingProjectIssue.ALIGNMENT_REQUIRES_GENERATED_VOICE in issues)
    }

    @Test fun validAlignedSegmentMustHaveTranscriptAndTranslation() {
        val segment = DialogueSegment(
            id = "line-2", startMs = 3000, endMs = 4000,
            sourceText = "I am here.", translatedText = "मैं यहाँ हूँ।",
            speakerId = "speaker-1", stage = DialogueStage.ALIGNED
        )
        val project = validProject().copy(segments = listOf(segment))
        assertEquals(emptyList<DubbingProjectIssue>(), DubbingProjectValidator.validate(project))
    }
}

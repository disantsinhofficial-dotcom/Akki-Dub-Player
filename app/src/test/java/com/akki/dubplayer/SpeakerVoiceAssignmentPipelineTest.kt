package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SpeakerVoiceAssignmentPipelineTest {
    private val voices = listOf(
        HindiVoiceProfile("hi-voice-a", "provider-a", "hi-IN", "warm"),
        HindiVoiceProfile("hi-voice-b", "provider-a", "hi-IN", "bright")
    )
    private val speakers = listOf(
        DubbingSpeaker("speaker-a", "Character A", voiceId = "hi-voice-a"),
        DubbingSpeaker("speaker-b", "Character B", voiceId = "hi-voice-b")
    )
    private val dialogue = listOf(
        TranslatedDialogue("line-1", 100L, 900L, "Hello", "Namaste"),
        TranslatedDialogue("line-2", 1_000L, 1_800L, "Goodbye", "Alvida"),
        TranslatedDialogue("line-3", 2_000L, 2_700L, "Thanks", "Shukriya")
    )
    private val speakerMap = mapOf(
        "line-1" to "speaker-a",
        "line-2" to "speaker-b",
        "line-3" to "speaker-a"
    )

    @Test
    fun keepsOneSelectedVoicePerCharacterAcrossDialogue() {
        val result = SpeakerVoiceAssignmentPipeline().prepare(
            dialogue, speakers, voices, speakerMap
        )
        assertEquals("hi-voice-a", result[0].voiceProfile.id)
        assertEquals("hi-voice-b", result[1].voiceProfile.id)
        assertEquals("hi-voice-a", result[2].voiceProfile.id)
        assertEquals(100L, result[0].startMs)
        assertEquals(900L, result[0].endMs)
        assertEquals("Namaste", result[0].text)
    }

    @Test
    fun rejectsSpeakerWithoutSelectedVoice() {
        val noVoice = listOf(speakers.first().copy(voiceId = null))
        assertThrows(IllegalArgumentException::class.java) {
            SpeakerVoiceAssignmentPipeline().prepare(
                dialogue.take(1), noVoice, voices, mapOf("line-1" to "speaker-a")
            )
        }
    }

    @Test
    fun rejectsVoiceForWrongLanguage() {
        val wrongLanguage = listOf(voices.first().copy(languageTag = "en-US"))
        assertThrows(IllegalArgumentException::class.java) {
            SpeakerVoiceAssignmentPipeline().prepare(
                dialogue.take(1), speakers.take(1), wrongLanguage,
                mapOf("line-1" to "speaker-a")
            )
        }
    }

    @Test
    fun rejectsUnknownSpeakerReference() {
        assertThrows(IllegalArgumentException::class.java) {
            SpeakerVoiceAssignmentPipeline().prepare(
                dialogue.take(1), speakers, voices, mapOf("line-1" to "missing")
            )
        }
    }

    @Test
    fun rejectsVoiceCloneWithoutConsent() {
        val clone = listOf(
            speakers.first().copy(
                voiceSource = SpeakerVoiceSource.CONSENTED_CLONE,
                cloningConsentGranted = false
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            SpeakerVoiceAssignmentPipeline().prepare(
                dialogue.take(1), clone, voices, mapOf("line-1" to "speaker-a")
            )
        }
    }

    @Test
    fun rejectsMissingDiarizationMapping() {
        assertThrows(IllegalArgumentException::class.java) {
            SpeakerVoiceAssignmentPipeline().prepare(
                dialogue.take(1), speakers, voices, emptyMap()
            )
        }
    }
}

package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterVoiceAssignmentsTest {
    private val speakers = listOf(
        DubbingSpeaker("speaker-a", "Character A"),
        DubbingSpeaker("speaker-b", "Character B")
    )
    private val voices = listOf(
        HindiVoiceProfile("voice-a", AndroidHindiTtsEngine.PROVIDER_ID, "hi-IN"),
        HindiVoiceProfile("voice-b", AndroidHindiTtsEngine.PROVIDER_ID, "hi-IN")
    )

    @Test
    fun resolvesInstalledHindiVoiceSelectionsPerSpeaker() {
        val result = CharacterVoiceAssignments.resolve(
            speakers, voices, mapOf("speaker-a" to "voice-a", "speaker-b" to "voice-b")
        )
        assertEquals(setOf("speaker-a", "speaker-b"), result.keys)
        assertEquals("voice-a", result.getValue("speaker-a").id)
        assertEquals("voice-b", result.getValue("speaker-b").id)
    }

    @Test
    fun omitsMissingOrUnavailableSelections() {
        val result = CharacterVoiceAssignments.resolve(
            speakers, voices, mapOf("speaker-a" to "voice-a", "speaker-b" to "removed-voice")
        )
        assertEquals(setOf("speaker-a"), result.keys)
    }

    @Test
    fun rejectsDuplicateSpeakerIds() {
        assertTrue(runCatching {
            CharacterVoiceAssignments.resolve(
                listOf(speakers.first(), speakers.first()), voices, mapOf("speaker-a" to "voice-a")
            )
        }.isFailure)
    }
}

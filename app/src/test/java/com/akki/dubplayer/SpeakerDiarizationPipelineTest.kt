package com.akki.dubplayer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SpeakerDiarizationPipelineTest {

    private class FakeEngine(
        private val response: SpeakerDiarizationResponse
    ) : SpeakerDiarizationEngine {
        override val engineId = "test"
        override val mode = DubbingMode.CLOUD
        override suspend fun identify(request: SpeakerDiarizationRequest) = response
    }

    @Test
    fun assignsStableSpeakersWithoutChangingDialogueTimeline(): Unit = runBlocking {
        val input = listOf(
            TranscribedDialogue(1_000, 2_000, "Hello"),
            TranscribedDialogue(2_500, 3_500, "How are you?")
        )
        val engine = FakeEngine(
            SpeakerDiarizationResponse(
                listOf(
                    SpeakerAssignment("segment-0", "speaker-a", 0.96f),
                    SpeakerAssignment("segment-1", "speaker-b", 0.91f)
                )
            )
        )

        val result = SpeakerDiarizationPipeline().identify(
            input, engine, mapOf("speaker-a" to "Alex")
        )

        assertEquals("Alex", result.speakers.first { it.id == "speaker-a" }.displayName)
        assertEquals("Character 2", result.speakers.first { it.id == "speaker-b" }.displayName)
        assertEquals(1_000L, result.dialogue[0].startMs)
        assertEquals(2_000L, result.dialogue[0].endMs)
        assertEquals("Hello", result.dialogue[0].text)
        assertEquals("speaker-a", result.dialogue[0].speakerId)
    }

    @Test
    fun rejectsMissingSpeakerAssignments(): Unit = runBlocking {
        val input = listOf(TranscribedDialogue(0, 1_000, "Hello"))
        val engine = FakeEngine(SpeakerDiarizationResponse(emptyList()))

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { SpeakerDiarizationPipeline().identify(input, engine) }
        }
    }

    @Test
    fun rejectsDuplicateSpeakerAssignments(): Unit = runBlocking {
        val input = listOf(TranscribedDialogue(0, 1_000, "Hello"))
        val engine = FakeEngine(
            SpeakerDiarizationResponse(
                listOf(
                    SpeakerAssignment("segment-0", "speaker-a"),
                    SpeakerAssignment("segment-0", "speaker-b")
                )
            )
        )

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { SpeakerDiarizationPipeline().identify(input, engine) }
        }
    }

    @Test
    fun rejectsInvalidConfidence(): Unit {
        assertThrows(IllegalArgumentException::class.java) {
            SpeakerAssignment("segment-0", "speaker-a", 1.5f)
        }
    }
}

package com.akki.dubplayer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HindiDubbingSpeechStageTest {
    private val voice = HindiVoiceProfile("voice-hi", "test-provider", "hi-IN")
    private val requests = listOf(
        VoiceGenerationRequest("line-1", 1_000L, 2_000L, "नमस्ते", "speaker-a", voice),
        VoiceGenerationRequest("line-2", 3_000L, 4_000L, "फिर मिलेंगे", "speaker-b", voice)
    )

    @Test
    fun generatesAndAlignsEveryDialogue() = runBlocking {
        val progress = mutableListOf<Pair<Int, Int>>()
        val engine = FakeEngine { request ->
            SpeechSynthesisResponse(
                request.dialogueId,
                "file:///cache/${request.dialogueId}.wav",
                800L,
                24_000
            )
        }

        val result = HindiDubbingSpeechStage().generate(requests, engine) { done, total ->
            progress += done to total
        }

        assertEquals(listOf("line-1", "line-2"), result.synthesis.generated.map { it.dialogueId })
        assertEquals(listOf("line-1", "line-2"), result.alignment.alignments.map { it.dialogueId })
        assertTrue(result.alignment.overlongDialogueIds.isEmpty())
        assertTrue(result.alignment.overlapDialogueIds.isEmpty())
        assertEquals(listOf(1 to 2, 2 to 2), progress)
    }

    @Test
    fun reportsOverlongDialogueAndOverlap() = runBlocking {
        val engine = FakeEngine { request ->
            SpeechSynthesisResponse(request.dialogueId, "file:///cache/${request.dialogueId}.wav", 2_500L)
        }

        val result = HindiDubbingSpeechStage().generate(requests, engine)

        assertEquals(listOf("line-1", "line-2"), result.alignment.overlongDialogueIds)
        assertEquals(listOf("line-1"), result.alignment.overlapDialogueIds)
    }

    @Test
    fun rejectsEmptyRequestsBeforeCallingProvider() = runBlocking {
        var called = false
        val engine = FakeEngine {
            called = true
            SpeechSynthesisResponse(it.dialogueId, "file:///cache/audio.wav", 100L)
        }

        try {
            HindiDubbingSpeechStage().generate(emptyList(), engine)
            throw AssertionError("Expected empty request rejection")
        } catch (_: IllegalArgumentException) {
            assertEquals(false, called)
        }
    }

    private class FakeEngine(
        private val handler: (SpeechSynthesisRequest) -> SpeechSynthesisResponse
    ) : HindiSpeechSynthesisEngine {
        override val engineId = "test-hindi-tts"
        override val mode = DubbingMode.OFFLINE
        override suspend fun synthesize(request: SpeechSynthesisRequest) = handler(request)
    }
}

package com.akki.dubplayer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HindiSpeechSynthesisPipelineTest {
    private val profile = HindiVoiceProfile("voice-hindi-1", "test-provider", "hi-IN")
    private val requests = listOf(
        VoiceGenerationRequest("line-1", 1_000L, 1_800L, "Namaste", "speaker-a", profile),
        VoiceGenerationRequest("line-2", 2_000L, 2_900L, "Alvida", "speaker-b", profile)
    )

    @Test
    fun synthesizesEachDialogueAndPreservesIdsAndStartTimes(): Unit = runBlocking {
        val progress = mutableListOf<Pair<Int, Int>>()
        val engine = FakeSynthesisEngine { request ->
            SpeechSynthesisResponse(
                dialogueId = request.dialogueId,
                audioUri = "file:///generated/${request.dialogueId}.wav",
                durationMs = 650L,
                sampleRateHz = 24_000
            )
        }

        val result = HindiSpeechSynthesisPipeline().synthesize(requests, engine) { done, total ->
            progress += done to total
        }

        assertEquals(2, result.completedCount)
        assertEquals(2, result.totalCount)
        assertEquals(listOf("line-1", "line-2"), result.generated.map { it.dialogueId })
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertEquals(listOf(650L, 650L), result.generated.map { it.durationMs })
    }

    @Test
    fun rejectsProviderResponseForWrongDialogue(): Unit = runBlocking {
        val engine = FakeSynthesisEngine {
            SpeechSynthesisResponse("unexpected", "file:///wrong.wav", 500L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { HindiSpeechSynthesisPipeline().synthesize(requests, engine) }
        }
    }

    @Test
    fun rejectsDuplicateDialogueRequests() {
        val duplicate = listOf(requests.first(), requests.first())
        val engine = FakeSynthesisEngine { request ->
            SpeechSynthesisResponse(request.dialogueId, "file:///audio.wav", 500L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { HindiSpeechSynthesisPipeline().synthesize(duplicate, engine) }
        }
    }

    @Test
    fun rejectsEmptyRequestList() {
        val engine = FakeSynthesisEngine { request ->
            SpeechSynthesisResponse(request.dialogueId, "file:///audio.wav", 500L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { HindiSpeechSynthesisPipeline().synthesize(emptyList(), engine) }
        }
    }

    @Test
    fun rejectsInvalidHindiRequest() {
        assertThrows(IllegalArgumentException::class.java) {
            SpeechSynthesisRequest(
                dialogueId = "line-1",
                text = "Hello",
                voiceProfile = profile.copy(languageTag = "en-US"),
                targetLanguageTag = "hi-IN",
                desiredStartMs = 0L
            )
        }
    }


    @Test
    fun cleansCompletedTemporaryAudioWhenLaterDialogueSynthesisFails(): Unit = runBlocking {
        val cleaned = mutableListOf<SpeechSynthesisResponse>()
        val engine = object : HindiSpeechSynthesisEngine, HindiSpeechSynthesisArtifactCleaner {
            var calls = 0
            override val engineId = "partial-failure-test"
            override val mode = DubbingMode.OFFLINE
            override suspend fun synthesize(request: SpeechSynthesisRequest): SpeechSynthesisResponse {
                calls++
                if (calls == 2) throw IllegalStateException("second dialogue failed")
                return SpeechSynthesisResponse(request.dialogueId, "file:///temporary/line-1.wav", 500L)
            }
            override fun cleanupGeneratedAudio(generated: List<SpeechSynthesisResponse>) {
                cleaned += generated
            }
        }
        val failure = runCatching { HindiSpeechSynthesisPipeline().synthesize(requests, engine) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(listOf("line-1"), cleaned.map { it.dialogueId })
    }

    @Test
    fun cleansPartialAudioWhenProgressCallbackThrows(): Unit = runBlocking {
        val cleaned = mutableListOf<SpeechSynthesisResponse>()
        val engine = object : HindiSpeechSynthesisEngine, HindiSpeechSynthesisArtifactCleaner {
            override val engineId = "progress-failure-test"
            override val mode = DubbingMode.OFFLINE
            override suspend fun synthesize(request: SpeechSynthesisRequest) =
                SpeechSynthesisResponse(request.dialogueId, "file:///temporary/line.wav", 500L)
            override fun cleanupGeneratedAudio(generated: List<SpeechSynthesisResponse>) {
                cleaned += generated
            }
        }
        val failure = runCatching {
            HindiSpeechSynthesisPipeline().synthesize(requests, engine) { _, _ ->
                throw IllegalStateException("progress observer failed")
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(listOf("line-1"), cleaned.map { it.dialogueId })
    }

    private class FakeSynthesisEngine(
        private val handler: (SpeechSynthesisRequest) -> SpeechSynthesisResponse
    ) : HindiSpeechSynthesisEngine {
        override val engineId = "fake-hindi-tts"
        override val mode = DubbingMode.OFFLINE
        override suspend fun synthesize(request: SpeechSynthesisRequest) = handler(request)
    }
}

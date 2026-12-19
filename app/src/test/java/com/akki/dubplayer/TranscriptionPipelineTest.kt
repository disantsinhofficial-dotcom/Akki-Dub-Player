package com.akki.dubplayer

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptionPipelineTest {

    @Test
    fun mapsChunkLocalTimestampsToMovieTimelineAndReportsProgress() = runBlocking {
        val audioFile = File.createTempFile("akki-pipeline", ".m4a")
        try {
            val job = AudioTranscriptionJobPlanner.create(
                ExtractedAudio(audioFile, "audio/mp4a-latm", 65_000L, 100)
            )
            val engine = FakeTranscriptionEngine { request ->
                SpeechTranscriptionResponse(
                    detectedLanguageTag = "en-US",
                    dialogue = listOf(
                        TranscribedDialogue(
                            startMs = 1_000L,
                            endMs = 2_000L,
                            text = "Dialogue ${request.chunkStartMs}",
                            confidence = 0.9f
                        )
                    )
                )
            }
            val progress = mutableListOf<Pair<Int, Int>>()

            val result = TranscriptionPipeline().transcribe(job, engine) { done, total ->
                progress += done to total
            }

            assertEquals(3, result.completedChunks)
            assertEquals(3, result.totalChunks)
            assertEquals("en-US", result.detectedLanguageTag)
            assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
            assertEquals(3, result.dialogue.size)
            assertEquals(30_000L, result.dialogue[1].startMs)
            assertEquals(31_000L, result.dialogue[1].endMs)
        } finally {
            audioFile.delete()
        }
    }

    @Test
    fun mergesDuplicateDialogueFromOverlappingChunks() {
        val merged = TranscriptionSegmentDeduplicator.merge(
            listOf(
                TranscribedDialogue(29_500L, 30_500L, " Hello there ", 0.7f),
                TranscribedDialogue(29_800L, 30_700L, "hello there", 0.95f),
                TranscribedDialogue(31_000L, 32_000L, "Another line", 0.8f)
            )
        )

        assertEquals(2, merged.size)
        assertEquals(29_800L, merged.first().startMs)
        assertEquals(0.95f, merged.first().confidence)
        assertEquals("Another line", merged.last().text)
    }

    @Test
    fun doesNotMergeSameTextWhenTimeIntervalsDoNotOverlap() {
        val merged = TranscriptionSegmentDeduplicator.merge(
            listOf(
                TranscribedDialogue(1_000L, 1_500L, "Yes"),
                TranscribedDialogue(5_000L, 5_500L, "Yes")
            )
        )

        assertEquals(2, merged.size)
    }

    @Test
    fun rejectsInvalidEngineTimestampsInsteadOfCorruptingMovieTimeline() = runBlocking {
        val audioFile = File.createTempFile("akki-pipeline", ".m4a")
        try {
            val job = AudioTranscriptionJobPlanner.create(
                ExtractedAudio(audioFile, "audio/mp4a-latm", 10_000L, 20)
            )
            val engine = FakeTranscriptionEngine {
                SpeechTranscriptionResponse(
                    "en-US",
                    listOf(TranscribedDialogue(-10L, 500L, "Invalid"))
                )
            }

            val result = TranscriptionPipeline().transcribe(job, engine)

            assertTrue(result.dialogue.isEmpty())
        } finally {
            audioFile.delete()
        }
    }

    private class FakeTranscriptionEngine(
        private val response: (SpeechTranscriptionRequest) -> SpeechTranscriptionResponse
    ) : SpeechTranscriptionEngine {
        override val engineId: String = "test"
        override val mode: DubbingMode = DubbingMode.OFFLINE

        override suspend fun transcribe(
            request: SpeechTranscriptionRequest
        ): SpeechTranscriptionResponse = response(request)
    }
}

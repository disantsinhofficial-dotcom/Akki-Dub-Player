package com.akki.dubplayer

import android.content.Context
import android.net.Uri
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

class HindiDubbingPreparationPipelineTest {

    @Test
    fun connectsTranscriptionDiarizationTranslationAndVoiceAssignment() = runBlocking {
        val audio = File.createTempFile("akki-preparation", ".m4a")
        try {
            val project = DubbingProject(
                id = "movie-1",
                sourceVideoUri = "content://movie/1",
                mode = DubbingMode.OFFLINE
            )
            val recognition = FakeTranscriptionEngine()
            val diarization = FakeDiarizationEngine()
            val translation = FakeTranslationEngine()
            val voice = HindiVoiceProfile("hindi-female-1", "android-system-tts", "hi-IN")

            val result = HindiDubbingPreparationPipeline(
                extractAudio = { _, _ ->
                    ExtractedAudio(audio, "audio/mp4a-latm", 5_000L, 10)
                }
            ).prepare(
                context = Mockito.mock(Context::class.java),
                sourceVideoUri = mockMovieUri(),
                project = project,
                transcriptionEngine = recognition,
                diarizationEngine = diarization,
                translationEngine = translation,
                voiceProfilesBySpeakerId = mapOf("speaker-a" to voice)
            )

            assertEquals(1, result.transcription.dialogue.size)
            assertEquals("Namaste!", result.translation.dialogue.single().translatedText)
            assertEquals("speaker-a", result.project.segments.single().speakerId)
            assertEquals("hindi-female-1", result.voiceRequests.single().voiceProfile.id)
            assertEquals(DialogueStage.TRANSLATED, result.project.segments.single().stage)
            assertTrue(recognition.called)
            assertTrue(diarization.called)
            assertTrue(translation.called)
        } finally {
            audio.delete()
        }
    }

    @Test
    fun deletesExtractedAudioWhenPreparationFails() = runBlocking {
        val audio = File.createTempFile("akki-preparation-failure", ".m4a")
        val project = DubbingProject("movie-1", "content://movie/1")

        try {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    HindiDubbingPreparationPipeline(
                        extractAudio = { _, _ ->
                            ExtractedAudio(audio, "audio/mp4a-latm", 5_000L, 10)
                        }
                    ).prepare(
                        context = Mockito.mock(Context::class.java),
                        sourceVideoUri = mockMovieUri(),
                        project = project,
                        transcriptionEngine = FakeTranscriptionEngine(empty = true),
                        diarizationEngine = FakeDiarizationEngine(),
                        translationEngine = FakeTranslationEngine(),
                        voiceProfilesBySpeakerId = emptyMap()
                    )
                }
            }
            assertFalse(audio.exists())
        } finally {
            audio.delete()
        }
    }

    private fun mockMovieUri(): Uri =
        Mockito.mock(Uri::class.java).also {
            Mockito.doReturn("content://movie/1").`when`(it).toString()
        }

    private class FakeTranscriptionEngine(
        private val empty: Boolean = false
    ) : SpeechTranscriptionEngine {
        var called = false
        override val engineId = "test-stt"
        override val mode = DubbingMode.OFFLINE
        override suspend fun transcribe(request: SpeechTranscriptionRequest): SpeechTranscriptionResponse {
            called = true
            return SpeechTranscriptionResponse(
                "en-US",
                if (empty) emptyList() else listOf(TranscribedDialogue(500L, 1_500L, "Hello there"))
            )
        }
    }

    private class FakeDiarizationEngine : SpeakerDiarizationEngine {
        var called = false
        override val engineId = "test-diarization"
        override val mode = DubbingMode.OFFLINE
        override suspend fun identify(request: SpeakerDiarizationRequest): SpeakerDiarizationResponse {
            called = true
            return SpeakerDiarizationResponse(
                request.dialogue.map { SpeakerAssignment(it.dialogueId, "speaker-a", 0.99f) }
            )
        }
    }

    private class FakeTranslationEngine : DialogueTranslationEngine {
        var called = false
        override val engineId = "test-translation"
        override val mode = DubbingMode.OFFLINE
        override suspend fun translate(request: DialogueTranslationRequest): DialogueTranslationResponse {
            called = true
            return DialogueTranslationResponse(
                request.segments.associate { it.id to "Namaste!" }
            )
        }
    }
}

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
            assertEquals(audio, diarization.audioFile)
            assertTrue(translation.called)
        } finally {
            audio.delete()
        }
    }

    @Test
    fun analysisExposesDetectedCharactersBeforeVoiceAssignment() = runBlocking {
        val audio = File.createTempFile("akki-analysis-stage", ".m4a")
        try {
            val project = DubbingProject("movie-analysis", "content://movie/1", mode = DubbingMode.OFFLINE)
            val pipeline = HindiDubbingPreparationPipeline(
                extractAudio = { _, _ -> ExtractedAudio(audio, "audio/mp4a-latm", 5_000L, 10) }
            )
            val analysis = pipeline.analyze(
                context = Mockito.mock(Context::class.java),
                sourceVideoUri = mockMovieUri(),
                project = project,
                transcriptionEngine = FakeTranscriptionEngine(),
                diarizationEngine = FakeDiarizationEngine(),
                translationEngine = FakeTranslationEngine()
            )
            assertEquals(listOf("speaker-a"), analysis.diarization.speakers.map { it.id })
            assertEquals("Namaste!", analysis.translation.dialogue.single().translatedText)
            assertEquals("speaker-a", analysis.project.segments.single().speakerId)
            assertTrue(analysis.project.speakers.single().voiceId == null)
            assertFalse(audio.exists())

            val voice = HindiVoiceProfile("hindi-female-1", "android-system-tts", "hi-IN")
            val prepared = pipeline.assignVoices(analysis, mapOf("speaker-a" to voice))
            assertEquals("hindi-female-1", prepared.project.speakers.single().voiceId)
            assertEquals("hindi-female-1", prepared.voiceRequests.single().voiceProfile.id)
        } finally {
            audio.delete()
        }
    }

    @Test
    fun reportsPreparationStagesInOrderWithCompletedBoundaries() = runBlocking {
        val audio = File.createTempFile("akki-preparation-progress", ".m4a")
        try {
            val project = DubbingProject(
                id = "movie-progress",
                sourceVideoUri = "content://movie/1",
                mode = DubbingMode.OFFLINE
            )
            val events = mutableListOf<Triple<HindiDubbingPreparationStage, Int, Int>>()
            val voice = HindiVoiceProfile("hindi-female-1", "android-system-tts", "hi-IN")

            HindiDubbingPreparationPipeline(
                extractAudio = { _, _ ->
                    ExtractedAudio(audio, "audio/mp4a-latm", 5_000L, 10)
                }
            ).prepare(
                context = Mockito.mock(Context::class.java),
                sourceVideoUri = mockMovieUri(),
                project = project,
                transcriptionEngine = FakeTranscriptionEngine(),
                diarizationEngine = FakeDiarizationEngine(),
                translationEngine = FakeTranslationEngine(),
                voiceProfilesBySpeakerId = mapOf("speaker-a" to voice),
                onProgress = { stage, completed, total ->
                    events += Triple(stage, completed, total)
                }
            )

            val stages = events.map { it.first }.distinct()
            assertEquals(
                listOf(
                    HindiDubbingPreparationStage.EXTRACTING_AUDIO,
                    HindiDubbingPreparationStage.TRANSCRIBING,
                    HindiDubbingPreparationStage.IDENTIFYING_SPEAKERS,
                    HindiDubbingPreparationStage.TRANSLATING,
                    HindiDubbingPreparationStage.PREPARING_VOICES
                ),
                stages
            )
            assertEquals(
                Triple(HindiDubbingPreparationStage.EXTRACTING_AUDIO, 0, 1),
                events.first()
            )
            assertEquals(
                Triple(HindiDubbingPreparationStage.EXTRACTING_AUDIO, 1, 1),
                events.last { it.first == HindiDubbingPreparationStage.EXTRACTING_AUDIO }
            )
            assertTrue(events.filter { it.second >= 0 }.all { it.second <= it.third })
            assertEquals(
                events.last { it.first == HindiDubbingPreparationStage.IDENTIFYING_SPEAKERS }.third,
                events.last { it.first == HindiDubbingPreparationStage.IDENTIFYING_SPEAKERS }.second
            )
            assertEquals(
                events.last { it.first == HindiDubbingPreparationStage.PREPARING_VOICES }.third,
                events.last { it.first == HindiDubbingPreparationStage.PREPARING_VOICES }.second
            )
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
        var audioFile: File? = null
        override val engineId = "test-diarization"
        override val mode = DubbingMode.OFFLINE
        override suspend fun identify(request: SpeakerDiarizationRequest): SpeakerDiarizationResponse {
            called = true
            audioFile = request.audioFile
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

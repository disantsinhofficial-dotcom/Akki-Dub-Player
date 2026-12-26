package com.akki.dubplayer

import kotlinx.coroutines.runBlocking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HindiDubbingMovieExportWorkflowTest {
    private val voice = HindiVoiceProfile("hi-1", "provider", "hi-IN")
    private val project = DubbingProject(
        id = "movie-project",
        sourceVideoUri = "content://movie/source",
        speakers = listOf(
            DubbingSpeaker("speaker-a", "Narrator", voiceId = voice.id)
        )
    )
    private val requests = listOf(
        VoiceGenerationRequest("line-1", 1_000L, 2_000L, "नमस्ते", "speaker-a", voice)
    )

    private fun speechResult(
        generated: List<SpeechSynthesisResponse> = listOf(
            SpeechSynthesisResponse("line-1", "file:///cache/line-1.wav", 800L)
        ),
        completed: Int = generated.size
    ): HindiDubbingSpeechStageResult {
        val alignment = SpeechAudioAlignmentPlanner.plan(requests, generated)
        return HindiDubbingSpeechStageResult(
            SpeechSynthesisResult(generated, completed, requests.size),
            alignment
        )
    }

    @Test
    fun exportProgressReportsStartThenCompletionAfterSuccessfulExport() = runBlocking {
        val events = mutableListOf<String>()

        val result = exportWithProgress(
            onStarting = { events += "starting" },
            onCompleted = { events += "completed" }
        ) {
            events += "export"
            "output.mp4"
        }

        assertEquals("output.mp4", result)
        assertEquals(listOf("starting", "export", "completed"), events)
    }

    @Test
    fun exportProgressDoesNotReportCompletionWhenExportFails() = runBlocking {
        val events = mutableListOf<String>()

        val failure = runCatching {
            exportWithProgress(
                onStarting = { events += "starting" },
                onCompleted = { events += "completed" }
            ) {
                events += "export"
                throw IllegalStateException("mux failed")
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(listOf("starting", "export"), events)
    }

    @Test
    fun exportProgressDoesNotReportCompletionWhenExportIsCancelled() = runBlocking {
        val events = mutableListOf<String>()

        val failure = runCatching {
            exportWithProgress(
                onStarting = { events += "starting" },
                onCompleted = { events += "completed" }
            ) {
                events += "export"
                throw kotlinx.coroutines.CancellationException("export cancelled")
            }
        }.exceptionOrNull()

        assertTrue(failure is kotlinx.coroutines.CancellationException)
        assertEquals(listOf("starting", "export"), events)
    }

    @Test
    fun buildsManifestFromCompletedHindiSpeechAndPreservesMovieSource() {
        val manifest = HindiDubbingMovieExportWorkflow().buildRenderManifest(
            project = project,
            requests = requests,
            speech = speechResult()
        )

        assertEquals("movie-project", manifest.projectId)
        assertEquals("content://movie/source", manifest.sourceVideoUri)
        assertEquals(listOf("line-1"), manifest.clips.map { it.dialogueId })
        assertEquals("file:///cache/line-1.wav", manifest.clips.single().audioUri)
        assertEquals("speaker-a", manifest.clips.single().speakerId)
    }

    @Test
    fun rejectsIncompleteSpeechBeforeManifestCanBeExported() {
        val result = runCatching {
            HindiDubbingMovieExportWorkflow().buildRenderManifest(
                project = project,
                requests = requests,
                speech = speechResult(completed = 0)
            )
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun rejectsRequestsForSpeakersOutsideTheProject() {
        val unknownSpeakerRequest = requests.map { it.copy(speakerId = "missing-speaker") }
        val result = runCatching {
            HindiDubbingMovieExportWorkflow().buildRenderManifest(
                project = project,
                requests = unknownSpeakerRequest,
                speech = speechResult()
            )
        }
        assertTrue(result.isFailure)
    }

    @Test
    fun rejectsNonHindiProjectBeforeRendering() {
        val englishProject = project.copy(targetLanguageTag = "en-US")
        val result = runCatching {
            HindiDubbingMovieExportWorkflow().buildRenderManifest(
                project = englishProject,
                requests = requests,
                speech = speechResult()
            )
        }
        assertTrue(result.isFailure)
    }
}

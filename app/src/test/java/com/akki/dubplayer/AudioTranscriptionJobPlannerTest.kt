package com.akki.dubplayer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTranscriptionJobPlannerTest {

    @Test
    fun createsOverlappingRequestsOnOneExtractedAudioFile() {
        val audioFile = File.createTempFile("akki-audio-test", ".m4a")
        try {
            val audio = ExtractedAudio(
                file = audioFile,
                mimeType = "audio/mp4a-latm",
                durationMs = 65_000L,
                sampleCount = 100
            )

            val job = AudioTranscriptionJobPlanner.create(audio)

            assertEquals(audioFile.absolutePath, job.audioFilePath)
            assertEquals("en-US", job.languageTag)
            assertEquals(65_000L, job.durationMs)
            assertEquals(3, job.requests.size)
            assertTrue(job.requests.all { it.audioFilePath == audioFile.absolutePath })
            assertEquals(0L, job.requests[0].chunkStartMs)
            assertEquals(30_000L, job.requests[0].chunkEndMs)
            assertEquals(29_000L, job.requests[1].chunkStartMs)
            assertEquals(59_000L, job.requests[1].chunkEndMs)
            assertEquals(58_000L, job.requests[2].chunkStartMs)
            assertEquals(65_000L, job.requests[2].chunkEndMs)
        } finally {
            audioFile.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingExtractedFile() {
        val missing = File.createTempFile("akki-missing", ".m4a").apply { delete() }
        AudioTranscriptionJobPlanner.create(
            ExtractedAudio(missing, "audio/mp4a-latm", 10_000L, 10)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankLanguageTag() {
        val audioFile = File.createTempFile("akki-audio-test", ".m4a")
        try {
            AudioTranscriptionJobPlanner.create(
                ExtractedAudio(audioFile, "audio/mp4a-latm", 10_000L, 10),
                languageTag = " "
            )
        } finally {
            audioFile.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroDuration() {
        val audioFile = File.createTempFile("akki-audio-test", ".m4a")
        try {
            AudioTranscriptionJobPlanner.create(
                ExtractedAudio(audioFile, "audio/mp4a-latm", 0L, 0)
            )
        } finally {
            audioFile.delete()
        }
    }
}

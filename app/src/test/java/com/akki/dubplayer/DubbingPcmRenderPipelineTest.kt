package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class DubbingPcmRenderPipelineTest {
    private fun manifest(source: String = "content://movie") = DubbingRenderManifest(
        projectId = "project",
        sourceVideoUri = source,
        clips = listOf(
            DubbingRenderClip(
                dialogueId = "line-1",
                speakerId = "speaker-1",
                audioUri = "file://line-1",
                timelineStartMs = 0,
                sourceDurationMs = 4,
                playbackSpeed = 1f,
                timelineEndMs = 4,
                gain = 1f
            )
        ),
        originalAudioBaseGain = 1f,
        originalAudioDuckingWindows = emptyList()
    )

    @Test fun combinesDecodedMovieAndHindiDialogueSamples() {
        val result = DubbingPcmRenderPipeline.mixDecodedSource(
            sourceUri = "content://movie",
            sourceAudio = DecodedMovieAudioPcm(shortArrayOf(100, 200, 300, 400), 8000, 1),
            manifest = manifest(),
            dialogueAudio = listOf(
                DecodedDialoguePcm("line-1", shortArrayOf(10, 20, 30, 40), 8000, 1)
            )
        )

        assertEquals(listOf(110, 220, 330, 440), result.samples.map { it.toInt() })
        assertEquals(8000, result.sampleRateHz)
        assertEquals(1, result.channelCount)
    }

    @Test fun rejectsManifestForDifferentMovieUri() {
        val result = runCatching {
            DubbingPcmRenderPipeline.mixDecodedSource(
                sourceUri = "content://another-movie",
                sourceAudio = DecodedMovieAudioPcm(shortArrayOf(100), 8000, 1),
                manifest = manifest(),
                dialogueAudio = listOf(
                    DecodedDialoguePcm("line-1", shortArrayOf(10), 8000, 1)
                )
            )
        }
        assertEquals(true, result.isFailure)
    }
}

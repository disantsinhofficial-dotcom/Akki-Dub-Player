package com.akki.dubplayer

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun sourceAudio() =
        DecodedMovieAudioPcm(shortArrayOf(100, 200, 300, 400), 8000, 1)

    private fun dialogueAudio() = listOf(
        DecodedDialoguePcm("line-1", shortArrayOf(10, 20, 30, 40), 8000, 1)
    )

    @Test fun combinesDecodedMovieAndHindiDialogueSamples() {
        val result = DubbingPcmRenderPipeline.mixDecodedSource(
            sourceUri = "content://movie",
            sourceAudio = sourceAudio(),
            manifest = manifest(),
            dialogueAudio = dialogueAudio()
        )

        assertEquals(listOf(110, 220, 330, 440), result.samples.map { it.toInt() })
        assertEquals(8000, result.sampleRateHz)
        assertEquals(1, result.channelCount)
    }

    @Test fun exportsMixedAudioAsWav() {
        val output = ByteArrayOutputStream()
        DubbingPcmRenderPipeline.mixAndWriteWav(
            sourceUri = "content://movie",
            sourceAudio = sourceAudio(),
            manifest = manifest(),
            dialogueAudio = dialogueAudio(),
            output = output
        )

        val bytes = output.toByteArray()
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(8, littleEndianInt(bytes, 40))
        assertEquals(52, bytes.size)
        assertEquals(110 and 0xFF, bytes[44].toInt() and 0xFF)
        assertEquals(220 and 0xFF, bytes[46].toInt() and 0xFF)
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

    @Test fun rejectsWrongMovieBeforeWritingWavBytes() {
        val output = ByteArrayOutputStream()
        val result = runCatching {
            DubbingPcmRenderPipeline.mixAndWriteWav(
                sourceUri = "content://different-movie",
                sourceAudio = sourceAudio(),
                manifest = manifest(),
                dialogueAudio = dialogueAudio(),
                output = output
            )
        }
        assertTrue(result.isFailure)
        assertEquals(0, output.size())
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}

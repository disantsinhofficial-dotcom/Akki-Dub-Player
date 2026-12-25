package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DubbingExportPreflightTest {
    private val request = DubbingExportRequest(
        "content://movie/source",
        "content://cache/audio.m4a",
        "content://output/final.mp4"
    )

    private fun clip(
        id: String = "line-1",
        start: Long = 1_000L,
        end: Long = 1_800L,
        speed: Float = 1f,
        gain: Float = 1f
    ) = DubbingRenderClip(
        dialogueId = id,
        speakerId = "speaker-1",
        audioUri = "file:///cache/$id.wav",
        timelineStartMs = start,
        sourceDurationMs = 800L,
        playbackSpeed = speed,
        timelineEndMs = end,
        gain = gain
    )

    private fun manifest(
        clips: List<DubbingRenderClip> = listOf(clip()),
        source: String = request.sourceVideoUri,
        baseGain: Float = 1f,
        windows: List<OriginalAudioDuckingWindow> = emptyList()
    ) = DubbingRenderManifest("project-1", source, clips, baseGain, windows)

    @Test fun acceptsValidManifest() {
        DubbingExportPreflight.validate(request, manifest())
    }

    @Test fun rejectsSourceUriMismatchBeforeExport() {
        val result = runCatching {
            DubbingExportPreflight.validate(request, manifest(source = "content://another/movie"))
        }
        assertTrue(result.isFailure)
    }

    @Test fun rejectsDuplicateOrBlankDialogueIds() {
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(), clip())))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(id = " "))))
        }.isFailure)
    }

    @Test fun rejectsInvalidTimelineAndPlaybackMetadata() {
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(start = -1L))))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(end = 1_000L))))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(speed = Float.NaN))))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(speed = 0.5f))))
        }.isFailure)
    }

    @Test fun rejectsInvalidAudioReferencesAndGains() {
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip().copy(audioUri = " "))))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(clips = listOf(clip(gain = 2.1f))))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(baseGain = Float.POSITIVE_INFINITY))
        }.isFailure)
    }

    @Test fun rejectsUnorderedOrInvalidDuckingWindows() {
        val invalidOrder = listOf(
            OriginalAudioDuckingWindow(1_000L, 1_500L, 0.2f),
            OriginalAudioDuckingWindow(500L, 900L, 0.2f)
        )
        assertTrue(runCatching {
            DubbingExportPreflight.validate(request, manifest(windows = invalidOrder))
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportPreflight.validate(
                request, manifest(windows = listOf(OriginalAudioDuckingWindow(0L, 100L, Float.NaN)))
            )
        }.isFailure)
    }

    @Test fun preservesOrderedDuckingWindows() {
        val windows = listOf(
            OriginalAudioDuckingWindow(0L, 800L, 0.2f),
            OriginalAudioDuckingWindow(1_000L, 1_800L, 0.2f)
        )
        val value = manifest(windows = windows)
        DubbingExportPreflight.validate(request, value)
        assertEquals(windows, value.originalAudioDuckingWindows)
    }
}

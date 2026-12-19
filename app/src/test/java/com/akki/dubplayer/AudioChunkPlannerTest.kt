package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class AudioChunkPlannerTest {
    @Test fun plansSingleChunkForShortAudio() {
        assertEquals(
            listOf(AudioChunkWindow(0, 0L, 12_000L)),
            AudioChunkPlanner.plan(durationMs = 12_000L)
        )
    }

    @Test fun plansOverlappingWindowsWithoutGaps() {
        val windows = AudioChunkPlanner.plan(
            durationMs = 65_000L,
            chunkDurationMs = 30_000L,
            overlapMs = 1_000L
        )
        assertEquals(
            listOf(
                AudioChunkWindow(0, 0L, 30_000L),
                AudioChunkWindow(1, 29_000L, 59_000L),
                AudioChunkWindow(2, 58_000L, 65_000L)
            ),
            windows
        )
    }

    @Test fun emptyAudioProducesNoChunks() {
        assertEquals(emptyList<AudioChunkWindow>(), AudioChunkPlanner.plan(0L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverlapEqualToChunkDuration() {
        AudioChunkPlanner.plan(10_000L, 5_000L, 5_000L)
    }

    @Test fun mapsChunkLocalDialogueToAbsoluteMovieTime() {
        val window = AudioChunkWindow(2, 58_000L, 65_000L)
        val result = TranscriptionTimeline.toAbsoluteSegment(
            window, 500L, 2_000L, "  Hello there.  ", 0.92f
        )
        assertNotNull(result)
        assertEquals(58_500L, result!!.startMs)
        assertEquals(60_000L, result.endMs)
        assertEquals("Hello there.", result.text)
    }

    @Test fun rejectsDialogueOutsideChunkOrWithoutText() {
        val window = AudioChunkWindow(0, 0L, 10_000L)
        assertNull(TranscriptionTimeline.toAbsoluteSegment(window, 1_000L, 11_000L, "Hello"))
        assertNull(TranscriptionTimeline.toAbsoluteSegment(window, 1_000L, 2_000L, " "))
    }
}

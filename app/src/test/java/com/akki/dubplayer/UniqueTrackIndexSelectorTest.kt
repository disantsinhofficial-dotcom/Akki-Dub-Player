package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniqueTrackIndexSelectorTest {
    @Test fun selectsTheOnlyMatchingTrack() {
        val tracks = listOf("audio/opus", "video/avc", "audio/mp4a-latm")
        assertEquals(
            1,
            UniqueTrackIndexSelector.select(tracks.size, tracks::get) { it.startsWith("video/") }
        )
    }

    @Test fun rejectsMissingAndAmbiguousTracks() {
        val tracks = listOf("audio/opus", "video/avc", "video/hevc")
        assertTrue(runCatching {
            UniqueTrackIndexSelector.select(tracks.size, tracks::get) { it == "audio/aac" }
        }.isFailure)
        assertTrue(runCatching {
            UniqueTrackIndexSelector.select(tracks.size, tracks::get) { it.startsWith("video/") }
        }.isFailure)
    }

    @Test fun rejectsNegativeTrackCount() {
        assertTrue(runCatching {
            UniqueTrackIndexSelector.select(-1, { null }) { true }
        }.isFailure)
    }
}

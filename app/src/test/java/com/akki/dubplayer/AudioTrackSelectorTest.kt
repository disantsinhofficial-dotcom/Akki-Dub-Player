package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTrackSelectorTest {

    @Test
    fun selectsFirstAudioTrackAfterVideoTracks() {
        val tracks = listOf(
            "video/avc",
            "video/hevc",
            "audio/mp4a-latm",
            "audio/opus"
        )

        assertEquals(2, AudioTrackSelector.firstAudioTrackIndex(tracks))
    }

    @Test
    fun returnsMinusOneWhenNoAudioTrackExists() {
        assertEquals(
            -1,
            AudioTrackSelector.firstAudioTrackIndex(listOf("video/avc", "text/vtt"))
        )
    }

    @Test
    fun ignoresNullAndNonAudioMimeTypes() {
        assertEquals(
            2,
            AudioTrackSelector.firstAudioTrackIndex(listOf(null, "application/octet-stream", "audio/aac"))
        )
    }

    @Test
    fun handlesEmptyTrackList() {
        assertTrue(AudioTrackSelector.firstAudioTrackIndex(emptyList()) < 0)
    }
}

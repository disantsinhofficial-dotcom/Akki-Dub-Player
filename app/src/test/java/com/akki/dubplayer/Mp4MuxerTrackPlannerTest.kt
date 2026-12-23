package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4MuxerTrackPlannerTest {
    private val video = MuxerTrackDescriptor(
        trackIndex = 2,
        mimeType = "video/avc"
    )
    private val aac = MuxerTrackDescriptor(
        trackIndex = 0,
        mimeType = Mp4MuxerTrackPlanner.AAC_LC_MIME,
        sampleRateHz = 48_000,
        channelCount = 2
    )

    @Test fun plansVideoCopyAndGeneratedAacTrack() {
        val plan = Mp4MuxerTrackPlanner.plan(
            sourceTracks = listOf(
                MuxerTrackDescriptor(0, "audio/opus"),
                video
            ),
            encodedHindiAudioTracks = listOf(aac)
        )

        assertEquals(video, plan.videoTrack)
        assertEquals(aac, plan.audioTrack)
        assertTrue(plan.preserveVideoTimestamps)
        assertEquals(0L, plan.audioTimestampOffsetUs)
    }

    @Test fun rejectsMissingOrAmbiguousVideoTrack() {
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(emptyList(), listOf(aac))
        }.isFailure)
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(
                listOf(video, video.copy(trackIndex = 3)),
                listOf(aac)
            )
        }.isFailure)
    }

    @Test fun rejectsMissingOrAmbiguousAacTrack() {
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(listOf(video), emptyList())
        }.isFailure)
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(listOf(video), listOf(aac, aac.copy(trackIndex = 1)))
        }.isFailure)
    }

    @Test fun rejectsEncryptedTracksAndInvalidAudioFormat() {
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(listOf(video.copy(encrypted = true)), listOf(aac))
        }.isFailure)
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(listOf(video), listOf(aac.copy(sampleRateHz = 7_000)))
        }.isFailure)
        assertTrue(runCatching {
            Mp4MuxerTrackPlanner.plan(listOf(video), listOf(aac.copy(channelCount = 6)))
        }.isFailure)
    }
}

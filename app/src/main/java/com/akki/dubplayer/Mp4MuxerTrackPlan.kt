package com.akki.dubplayer

/**
 * Metadata-only preflight plan for combining an existing encoded movie video
 * track with a separately encoded AAC-LC Hindi audio track into MP4.
 *
 * This does not perform encoding or muxing. The Android MediaMuxer stage
 * consumes this validated plan in the next renderer integration step.
 */
data class MuxerTrackDescriptor(
    val trackIndex: Int,
    val mimeType: String,
    val sampleRateHz: Int? = null,
    val channelCount: Int? = null,
    val encrypted: Boolean = false
)

data class Mp4MuxerTrackPlan(
    val videoTrack: MuxerTrackDescriptor,
    val audioTrack: MuxerTrackDescriptor,
    val preserveVideoTimestamps: Boolean = true,
    val audioTimestampOffsetUs: Long = 0L
)

object Mp4MuxerTrackPlanner {
    fun plan(
        sourceTracks: List<MuxerTrackDescriptor>,
        encodedHindiAudioTracks: List<MuxerTrackDescriptor>
    ): Mp4MuxerTrackPlan {
        val videoPosition = UniqueTrackIndexSelector.select(
            trackCount = sourceTracks.size,
            mimeAt = { index -> sourceTracks[index].mimeType },
            matches = { it.startsWith("video/") }
        )
        val video = sourceTracks[videoPosition]
        require(!video.encrypted) { "Encrypted video tracks cannot be muxed" }
        require(video.trackIndex >= 0) { "Video track index is invalid" }

        val audioCandidates = encodedHindiAudioTracks.filter {
            it.mimeType == AAC_LC_MIME
        }
        require(audioCandidates.size == 1) {
            "Exactly one encoded AAC-LC Hindi audio track is required"
        }
        val audio = audioCandidates.single()
        require(!audio.encrypted) { "Encrypted Hindi audio cannot be muxed" }
        require(audio.trackIndex >= 0) { "Hindi audio track index is invalid" }
        require(audio.sampleRateHz in SUPPORTED_SAMPLE_RATES) {
            "Hindi AAC sample rate is unsupported"
        }
        require(audio.channelCount in 1..2) {
            "Hindi AAC audio must be mono or stereo"
        }

        return Mp4MuxerTrackPlan(
            videoTrack = video,
            audioTrack = audio
        )
    }

    const val AAC_LC_MIME = "audio/mp4a-latm"
    private val SUPPORTED_SAMPLE_RATES = setOf(
        8_000, 11_025, 12_000, 16_000, 22_050, 24_000,
        32_000, 44_100, 48_000, 64_000, 88_200, 96_000
    )
}

package com.akki.dubplayer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Muxes the original encoded video track with a separately encoded Hindi AAC
 * track. Neither track is decoded or re-encoded.
 *
 * The caller must provide a writable output URI and an already encoded,
 * unencrypted AAC-LC audio file. The output is an MP4 container.
 */
class AndroidMp4Muxer {
    suspend fun mux(
        context: Context,
        sourceVideoUri: Uri,
        hindiAacUri: Uri,
        outputMp4Uri: Uri
    ): Mp4MuxResult = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        val outputDescriptor = resolver.openFileDescriptor(outputMp4Uri, "w")
            ?: throw IOException("Could not open the MP4 output destination.")

        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val video = MediaExtractor().also { videoExtractor = it }
            val audio = MediaExtractor().also { audioExtractor = it }
            video.setDataSource(context.applicationContext, sourceVideoUri, null)
            audio.setDataSource(context.applicationContext, hindiAacUri, null)

            val videoIndex = UniqueTrackIndexSelector.select(
                trackCount = video.trackCount,
                mimeAt = { index ->
                    video.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                },
                matches = { it.startsWith("video/") }
            )
            val audioIndex = UniqueTrackIndexSelector.select(
                trackCount = audio.trackCount,
                mimeAt = { index ->
                    audio.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                },
                matches = { it == Mp4MuxerTrackPlanner.AAC_LC_MIME }
            )

            val videoFormat = video.getTrackFormat(videoIndex)
            val audioFormat = audio.getTrackFormat(audioIndex)
            val sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            require(sampleRate in 8_000..96_000) { "Hindi AAC sample rate is unsupported." }
            require(channels in 1..2) { "Hindi AAC must be mono or stereo." }

            video.selectTrack(videoIndex)
            audio.selectTrack(audioIndex)

            muxer = MediaMuxer(
                outputDescriptor.fileDescriptor,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )
            val muxVideoIndex = muxer.addTrack(videoFormat)
            val muxAudioIndex = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            val videoBuffer = ByteBuffer.allocateDirect(MAX_SAMPLE_BUFFER_BYTES)
            val audioBuffer = ByteBuffer.allocateDirect(MAX_SAMPLE_BUFFER_BYTES)
            val videoInfo = MediaCodec.BufferInfo()
            val audioInfo = MediaCodec.BufferInfo()
            var videoDone = false
            var audioDone = false
            var videoSamples = 0L
            var audioSamples = 0L
            val videoTimestampValidator = TrackTimestampValidator("video")
            val audioTimestampValidator = TrackTimestampValidator("Hindi audio")

            while (!videoDone || !audioDone) {
                // MediaExtractor/MediaMuxer calls are blocking; check cancellation between samples.
                currentCoroutineContext().ensureActive()
                val writeVideoNext = when {
                    videoDone -> false
                    audioDone -> true
                    else -> video.sampleTime <= audio.sampleTime
                }

                if (writeVideoNext) {
                    val written = writeNextSample(
                        extractor = video,
                        muxer = muxer,
                        muxTrackIndex = muxVideoIndex,
                        buffer = videoBuffer,
                        info = videoInfo,
                        trackLabel = "video",
                        timestampValidator = videoTimestampValidator
                    )
                    videoSamples += written
                    videoDone = video.sampleTrackIndex < 0
                } else {
                    val written = writeNextSample(
                        extractor = audio,
                        muxer = muxer,
                        muxTrackIndex = muxAudioIndex,
                        buffer = audioBuffer,
                        info = audioInfo,
                        trackLabel = "Hindi audio",
                        timestampValidator = audioTimestampValidator
                    )
                    audioSamples += written
                    audioDone = audio.sampleTrackIndex < 0
                }
            }

            require(videoSamples > 0L && audioSamples > 0L) {
                "Muxing requires non-empty video and Hindi audio tracks."
            }
            Mp4MuxResult(videoSamples, audioSamples)
        } catch (cancelled: CancellationException) {
            // Preserve structured-concurrency cancellation; do not turn it into an I/O error.
            throw cancelled
        } catch (error: Exception) {
            if (error is IOException || error is IllegalArgumentException) throw error
            throw IOException("Could not mux the selected movie and Hindi audio.", error)
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
            runCatching { outputDescriptor.close() }
        }
    }

    private fun writeNextSample(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxTrackIndex: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        trackLabel: String,
        timestampValidator: TrackTimestampValidator
    ): Long {
        val size = extractor.sampleSize
        if (size < 0L) return 0L
        require(size <= MAX_SAMPLE_BUFFER_BYTES.toLong()) {
            "$trackLabel sample exceeds the supported muxer buffer size."
        }
        buffer.clear()
        val read = extractor.readSampleData(buffer, 0)
        validateExtractorSampleRead(size, read, trackLabel)
        require((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) == 0) {
            "Encrypted $trackLabel samples cannot be muxed."
        }
        val presentationTimeUs = timestampValidator.accept(extractor.sampleTime)
        info.set(
            0,
            read,
            presentationTimeUs,
            if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        )
        buffer.position(0)
        buffer.limit(read)
        muxer.writeSampleData(muxTrackIndex, buffer, info)
        extractor.advance()
        return 1L
    }

    companion object {
        private const val MAX_SAMPLE_BUFFER_BYTES = 16 * 1024 * 1024
    }
}

data class Mp4MuxResult(
    val videoSamplesWritten: Long,
    val hindiAudioSamplesWritten: Long
)

/** Rejects truncated or unexpectedly empty extractor reads before muxing a sample. */
internal fun validateExtractorSampleRead(expectedSize: Long, bytesRead: Int, trackLabel: String): Int {
    if (bytesRead < 0) throw IOException("Could not read the next $trackLabel sample.")
    if (expectedSize <= 0L || bytesRead.toLong() != expectedSize) {
        throw IOException(
            "$trackLabel sample read was incomplete: expected $expectedSize bytes, received $bytesRead."
        )
    }
    return bytesRead
}

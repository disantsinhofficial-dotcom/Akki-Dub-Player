package com.akki.dubplayer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

data class ExtractedAudio(
    val file: File,
    val mimeType: String,
    val durationMs: Long,
    val sampleCount: Int
)

/**
 * Remuxes the first unencrypted audio track from a user-selected video into a
 * standalone M4A file. No audio is decoded or altered, so source timing is kept.
 *
 * Callers receive a cache-owned file and should delete it when the dubbing job
 * no longer needs it. DRM-protected tracks are deliberately rejected.
 */
class MovieAudioExtractor {

    suspend fun extract(context: Context, sourceUri: Uri): ExtractedAudio =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            var outputFile: File? = null

            try {
                extractor.setDataSource(appContext, sourceUri, null)

                val mimeTypes = (0 until extractor.trackCount).map { index ->
                    extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                }
                val audioTrackIndex = AudioTrackSelector.firstAudioTrackIndex(mimeTypes)
                if (audioTrackIndex < 0) {
                    throw NoAudioTrackException("The selected video does not contain an audio track.")
                }

                val format = extractor.getTrackFormat(audioTrackIndex)
                val mimeType = format.getString(MediaFormat.KEY_MIME)
                    ?: throw UnsupportedAudioTrackException("The audio track has no MIME type.")
                val declaredDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
                } else {
                    0L
                }

                outputFile = File(
                    appContext.cacheDir,
                    "akki-audio-${UUID.randomUUID()}.m4a"
                )
                extractor.selectTrack(audioTrackIndex)
                muxer = MediaMuxer(
                    outputFile.absolutePath,
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                )
                val outputTrackIndex = muxer.addTrack(format)
                muxer.start()
                muxerStarted = true

                val maxInputSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(0)
                } else {
                    0
                }
                val buffer = java.nio.ByteBuffer.allocate(
                    maxOf(DEFAULT_BUFFER_BYTES, maxInputSize.coerceAtMost(MAX_BUFFER_BYTES))
                )
                val bufferInfo = MediaCodec.BufferInfo()
                var sampleCount = 0
                var lastPresentationTimeUs = 0L

                while (true) {
                    buffer.clear()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break

                    val sampleFlags = extractor.sampleFlags
                    if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
                        throw ProtectedAudioTrackException(
                            "This audio track is encrypted and cannot be extracted."
                        )
                    }

                    val presentationTimeUs = extractor.sampleTime
                    if (presentationTimeUs >= 0L) {
                        bufferInfo.set(
                            0,
                            sampleSize,
                            presentationTimeUs,
                            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else {
                                0
                            }
                        )
                        muxer.writeSampleData(outputTrackIndex, buffer, bufferInfo)
                        lastPresentationTimeUs = maxOf(lastPresentationTimeUs, presentationTimeUs)
                        sampleCount++
                    }
                    if (!extractor.advance()) break
                }

                if (sampleCount == 0 || outputFile.length() == 0L) {
                    throw EmptyAudioTrackException("The selected audio track contains no usable samples.")
                }

                ExtractedAudio(
                    file = outputFile,
                    mimeType = mimeType,
                    durationMs = (maxOf(declaredDurationUs, lastPresentationTimeUs) / 1_000L),
                    sampleCount = sampleCount
                )
            } catch (error: AudioExtractionException) {
                outputFile?.delete()
                throw error
            } catch (error: Exception) {
                outputFile?.delete()
                throw AudioExtractionException(
                    "Could not extract audio from the selected video.",
                    error
                )
            } finally {
                if (muxerStarted) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }
        }

    companion object {
        private const val DEFAULT_BUFFER_BYTES = 1 * 1024 * 1024
        private const val MAX_BUFFER_BYTES = 8 * 1024 * 1024
    }
}

internal object AudioTrackSelector {
    fun firstAudioTrackIndex(mimeTypes: List<String?>): Int =
        mimeTypes.indexOfFirst { mime -> mime?.startsWith("audio/") == true }
}

open class AudioExtractionException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

class NoAudioTrackException(message: String) : AudioExtractionException(message)
class UnsupportedAudioTrackException(message: String) : AudioExtractionException(message)
class ProtectedAudioTrackException(message: String) : AudioExtractionException(message)
class EmptyAudioTrackException(message: String) : AudioExtractionException(message)

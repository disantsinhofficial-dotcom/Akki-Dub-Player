package com.akki.dubplayer

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoded source audio in interleaved signed PCM16 form for the dubbing mixer. */
data class DecodedMovieAudioPcm(
    val samples: ShortArray,
    val sampleRateHz: Int,
    val channelCount: Int
) {
    init {
        require(sampleRateHz in 8_000..192_000) { "Decoded sample rate must be between 8 kHz and 192 kHz" }
        require(channelCount in 1..2) { "Decoded audio must be mono or stereo" }
        require(samples.isNotEmpty() && samples.size % channelCount == 0) {
            "Decoded samples must contain complete non-empty audio frames"
        }
    }

    val frameCount: Int get() = samples.size / channelCount
    val durationMs: Long get() = frameCount.toLong() * 1_000L / sampleRateHz
}

/**
 * Decodes an unencrypted audio track from a selected media URI to PCM16.
 *
 * This is the decode half of the render pipeline. It intentionally does not
 * encode or mux a finished video; callers must release the returned sample
 * array after mixing to avoid retaining large movie audio buffers.
 */
class MovieAudioPcmDecoder(
    private val maxDecodedBytes: Int = DEFAULT_MAX_DECODED_BYTES
) {
    init {
        require(maxDecodedBytes > 0) { "Decoded audio memory limit must be positive" }
    }

    suspend fun decode(context: Context, sourceUri: Uri): DecodedMovieAudioPcm =
        withContext(Dispatchers.IO) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            var codecStarted = false
            try {
                extractor.setDataSource(context.applicationContext, sourceUri, null)
                val trackIndex = AudioTrackSelector.firstAudioTrackIndex(
                    (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
                )
                if (trackIndex < 0) throw NoAudioTrackException("The selected media has no audio track.")
                val inputFormat = extractor.getTrackFormat(trackIndex)
                val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                    ?: throw UnsupportedAudioTrackException("The audio track MIME type is missing.")
                if (!mime.startsWith("audio/")) throw UnsupportedAudioTrackException("The selected track is not audio.")
                extractor.selectTrack(trackIndex)
                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(inputFormat, null, null, 0)
                codec.start()
                codecStarted = true

                val output = ByteArrayOutputStream()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var sampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 0)
                var channels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 0)
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

                while (!outputDone) {
                    currentCoroutineContext().ensureActive()
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputIndex)
                                ?: throw AudioDecodingException("Decoder input buffer is unavailable.")
                            inputBuffer.clear()
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
                                    throw ProtectedAudioTrackException("Encrypted audio cannot be decoded.")
                                }
                                codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }

                    when (val outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val format = codec.outputFormat
                            sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                            pcmEncoding = format.getIntegerOrDefault(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            val buffer = codec.getOutputBuffer(outputIndex)
                            if (buffer != null && info.size > 0) {
                                val chunk = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                chunk.position(info.offset)
                                chunk.limit(info.offset + info.size)
                                val bytes = ByteArray(chunk.remaining())
                                chunk.get(bytes)
                                val pcm = Pcm16SampleConverter.convert(bytes, pcmEncoding)
                                if (output.size().toLong() + pcm.size.toLong() * 2L > maxDecodedBytes) {
                                    throw AudioDecodingException("Decoded audio exceeds the configured memory limit.")
                                }
                                val pcmBytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                                pcm.forEach { pcmBytes.putShort(it) }
                                output.write(pcmBytes.array())
                            }
                            outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }

                if (sampleRate <= 0 || channels !in 1..2 || output.size() == 0) {
                    throw AudioDecodingException("Decoder produced no supported mono/stereo PCM audio.")
                }
                val bytes = output.toByteArray()
                if (bytes.size % (channels * 2) != 0) {
                    throw AudioDecodingException("Decoded PCM ended with an incomplete audio frame.")
                }
                val shortBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val samples = ShortArray(shortBuffer.remaining())
                shortBuffer.get(samples)
                DecodedMovieAudioPcm(samples, sampleRate, channels)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AudioExtractionException) {
                throw error
            } catch (error: AudioDecodingException) {
                throw error
            } catch (error: Exception) {
                throw AudioDecodingException("Could not decode the selected audio track.", error)
            } finally {
                if (codecStarted) runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }

    /**
     * Decodes the selected audio track directly into bounded, file-backed PCM16 storage.
     * The caller owns the returned store and must close/delete it when rendering finishes.
     */
    suspend fun decodeToFile(
        context: Context,
        sourceUri: Uri,
        cacheDirectory: java.io.File
    ): Pcm16FileStore = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var codecStarted = false
        var store: Pcm16FileStore? = null
        var completed = false
        try {
            extractor.setDataSource(context.applicationContext, sourceUri, null)
            val trackIndex = AudioTrackSelector.firstAudioTrackIndex(
                (0 until extractor.trackCount).map {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                }
            )
            if (trackIndex < 0) throw NoAudioTrackException("The selected media has no audio track.")
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw UnsupportedAudioTrackException("The audio track MIME type is missing.")
            if (!mime.startsWith("audio/")) throw UnsupportedAudioTrackException("The selected track is not audio.")
            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()
            codecStarted = true

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var sampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 0)
            var channels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 0)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: throw AudioDecodingException("Decoder input buffer is unavailable.")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
                                throw ProtectedAudioTrackException("Encrypted audio cannot be decoded.")
                            }
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = codec.outputFormat
                        sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        pcmEncoding = format.getIntegerOrDefault(
                            MediaFormat.KEY_PCM_ENCODING,
                            AudioFormat.ENCODING_PCM_16BIT
                        )
                        if (sampleRate !in 8_000..192_000 || channels !in 1..2) {
                            throw UnsupportedAudioTrackException("Decoder output must be 8–192 kHz mono or stereo.")
                        }
                        if (store == null) store = Pcm16FileStore.create(cacheDirectory, sampleRate, channels)
                        else if (store.sampleRateHz != sampleRate || store.channelCount != channels) {
                            throw AudioDecodingException("Decoder changed PCM format during the audio stream.")
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        try {
                            val buffer = codec.getOutputBuffer(outputIndex)
                            if (buffer != null && info.size > 0) {
                                val chunk = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                chunk.position(info.offset)
                                chunk.limit(info.offset + info.size)
                                val bytes = ByteArray(chunk.remaining())
                                chunk.get(bytes)
                                val pcm = Pcm16SampleConverter.convert(bytes, pcmEncoding)
                                if (pcm.isNotEmpty()) {
                                    if (sampleRate !in 8_000..192_000 || channels !in 1..2) {
                                        throw AudioDecodingException("Decoder did not provide a supported PCM format.")
                                    }
                                    val target = store ?: Pcm16FileStore.create(cacheDirectory, sampleRate, channels)
                                        .also { store = it }
                                    if (target.sampleRateHz != sampleRate || target.channelCount != channels) {
                                        throw AudioDecodingException("Decoder changed PCM format during the audio stream.")
                                    }
                                    target.append(pcm)
                                }
                            }
                            outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        } finally {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            }

            val result = store
                ?: throw AudioDecodingException("Decoder produced no supported mono/stereo PCM audio.")
            if (result.frameCount <= 0L) throw AudioDecodingException("Decoder produced an empty audio track.")
            completed = true
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AudioExtractionException) {
            throw error
        } catch (error: AudioDecodingException) {
            throw error
        } catch (error: Exception) {
            throw AudioDecodingException("Could not decode the selected audio track to temporary storage.", error)
        } finally {
            if (codecStarted) runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            if (!completed) runCatching { store?.delete() }
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, fallback: Int): Int =
        if (containsKey(key)) getInteger(key) else fallback

    companion object {
        private const val TIMEOUT_US = 10_000L
        private const val DEFAULT_MAX_DECODED_BYTES = 256 * 1024 * 1024
    }
}

/** Converts Android decoder PCM encodings to signed little-endian PCM16 samples. */
internal object Pcm16SampleConverter {
    fun convert(bytes: ByteArray, encoding: Int): ShortArray = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> {
            require(bytes.size % 2 == 0) { "PCM16 data must contain complete samples" }
            val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            ShortArray(input.remaining()).also(input::get)
        }
        AudioFormat.ENCODING_PCM_FLOAT -> {
            require(bytes.size % 4 == 0) { "Float PCM data must contain complete samples" }
            val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            ShortArray(input.remaining()) {
                val value = input.get().let { if (it.isFinite()) it else 0f }.coerceIn(-1f, 1f)
                if (value <= -1f) Short.MIN_VALUE else (value * Short.MAX_VALUE).toInt().toShort()
            }
        }
        AudioFormat.ENCODING_PCM_8BIT -> ShortArray(bytes.size) {
            (((bytes[it].toInt() and 0xff) - 128) shl 8).toShort()
        }
        else -> throw UnsupportedAudioTrackException("Decoder returned an unsupported PCM encoding: $encoding")
    }
}

class AudioDecodingException(message: String, cause: Throwable? = null) : IOException(message, cause)

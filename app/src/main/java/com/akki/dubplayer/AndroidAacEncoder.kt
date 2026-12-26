package com.akki.dubplayer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Validated AAC-LC encoder settings for the PCM-to-MP4 audio stage. */
data class AacEncodingConfig(
    val sampleRateHz: Int,
    val channelCount: Int,
    val bitRate: Int = 128_000
) {
    init {
        require(sampleRateHz in 8_000..96_000) { "AAC sample rate must be between 8 kHz and 96 kHz." }
        require(channelCount in 1..2) { "AAC output must be mono or stereo." }
        require(bitRate in 32_000..320_000) { "AAC bitrate must be between 32 and 320 kbps." }
    }
}

/**
 * Encodes the final mixed PCM16 audio into an AAC-LC MP4 audio file.
 * The resulting URI can be passed to AndroidMp4Muxer as its Hindi AAC input.
 */
class AndroidAacEncoder {
    suspend fun encode(
        context: Context,
        mix: Pcm16MixResult,
        outputM4aUri: Uri,
        config: AacEncodingConfig = AacEncodingConfig(mix.sampleRateHz, mix.channelCount)
    ): AacEncodeResult = withContext(Dispatchers.IO) {
        require(mix.samples.isNotEmpty() && mix.samples.size % mix.channelCount == 0) {
            "Mixed PCM must contain complete non-empty audio frames."
        }
        require(mix.sampleRateHz == config.sampleRateHz && mix.channelCount == config.channelCount) {
            "AAC configuration must match the mixed PCM format."
        }

        val resolver = context.applicationContext.contentResolver
        val descriptor = resolver.openFileDescriptor(outputM4aUri, "w")
            ?: throw IOException("Could not open the AAC output destination.")
        var codec: MediaCodec? = null
        var codecStarted = false
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var encodedSamples = 0L
        try {
            val format = MediaFormat.createAudioFormat(
                Mp4MuxerTrackPlanner.AAC_LC_MIME,
                config.sampleRateHz,
                config.channelCount
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, config.bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, INPUT_CHUNK_BYTES)
            }
            codec = MediaCodec.createEncoderByType(Mp4MuxerTrackPlanner.AAC_LC_MIME)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            codecStarted = true

            val bufferInfo = MediaCodec.BufferInfo()
            val frameBytes = config.channelCount * 2
            val totalFrames = mix.samples.size / config.channelCount
            var inputFrameOffset = 0
            var inputEosQueued = false
            var outputEos = false
            var muxTrackIndex = -1
            val timestampValidator = TrackTimestampValidator("encoded Hindi AAC")

            while (!outputEos) {
                currentCoroutineContext().ensureActive()

                if (!inputEosQueued) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("AAC encoder input buffer is unavailable.")
                        input.clear()
                        val capacityFrames = input.remaining() / frameBytes
                        val framesToWrite = minOf(capacityFrames, totalFrames - inputFrameOffset)
                        if (framesToWrite > 0) {
                            val pcmBytes = ByteBuffer.allocate(framesToWrite * frameBytes)
                                .order(ByteOrder.LITTLE_ENDIAN)
                            val startSample = inputFrameOffset * config.channelCount
                            for (i in 0 until framesToWrite * config.channelCount) {
                                pcmBytes.putShort(mix.samples[startSample + i])
                            }
                            pcmBytes.flip()
                            input.put(pcmBytes)
                            val ptsUs = pcmFramePositionToUs(inputFrameOffset.toLong(), config.sampleRateHz)
                            codec.queueInputBuffer(inputIndex, 0, pcmBytes.limit(), ptsUs, 0)
                            inputFrameOffset += framesToWrite
                        } else {
                            val ptsUs = pcmFramePositionToUs(totalFrames.toLong(), config.sampleRateHz)
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEosQueued = true
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(muxer == null) { "AAC encoder changed its output format more than once." }
                        muxer = MediaMuxer(
                            descriptor.fileDescriptor,
                            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                        )
                        muxTrackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    else -> if (outputIndex >= 0) {
                        try {
                            val output = codec.getOutputBuffer(outputIndex)
                            if (bufferInfo.size > 0) {
                                if (!muxerStarted || output == null) {
                                    throw IOException("AAC encoder produced data before its output format was ready.")
                                }
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                    timestampValidator.accept(bufferInfo.presentationTimeUs)
                                    val sample = output.duplicate()
                                    sample.position(bufferInfo.offset)
                                    sample.limit(bufferInfo.offset + bufferInfo.size)
                                    val info = MediaCodec.BufferInfo().apply {
                                        set(0, bufferInfo.size, bufferInfo.presentationTimeUs, 0)
                                    }
                                    val activeMuxer = muxer
                                        ?: throw IOException("AAC output muxer is unavailable.")
                                    activeMuxer.writeSampleData(muxTrackIndex, sample, info)
                                    encodedSamples++
                                }
                            }
                            outputEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        } finally {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            }

            require(muxerStarted && encodedSamples > 0L) {
                "AAC encoding completed without producing audio samples."
            }
            AacEncodeResult(encodedSamples, totalFrames.toLong(), config.sampleRateHz, config.channelCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error is IOException || error is IllegalArgumentException) throw error
            throw IOException("Could not encode the mixed Hindi audio as AAC.", error)
        } finally {
            if (codecStarted) runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { descriptor.close() }
        }
    }


    /**
     * Encodes a bounded PCM chunk stream directly to AAC. The producer is
     * back-pressured by a two-chunk channel; no complete mixed soundtrack is
     * retained in memory.
     */
    suspend fun encodeChunks(
        context: Context,
        sampleRateHz: Int,
        channelCount: Int,
        totalFrames: Long,
        outputM4aUri: Uri,
        config: AacEncodingConfig = AacEncodingConfig(sampleRateHz, channelCount),
        produce: suspend (suspend (Pcm16AudioChunk) -> Unit) -> Unit
    ): AacEncodeResult = withContext(Dispatchers.IO) {
        require(totalFrames > 0L) { "Streaming PCM must contain at least one frame." }
        require(sampleRateHz == config.sampleRateHz && channelCount == config.channelCount) {
            "AAC configuration must match the streaming PCM format."
        }
        val resolver = context.applicationContext.contentResolver
        val descriptor = resolver.openFileDescriptor(outputM4aUri, "w")
            ?: throw IOException("Could not open the AAC output destination.")
        var codec: MediaCodec? = null
        var codecStarted = false
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var encodedSamples = 0L
        try {
            coroutineScope {
                val chunks = Channel<Pcm16AudioChunk>(capacity = 2)
                val producer = launch {
                    try {
                        produce { chunk -> chunks.send(chunk) }
                        chunks.close()
                    } catch (error: Throwable) {
                        chunks.close(error)
                        throw error
                    }
                }
                try {
                    val format = MediaFormat.createAudioFormat(
                        Mp4MuxerTrackPlanner.AAC_LC_MIME, config.sampleRateHz, config.channelCount
                    ).apply {
                        setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        setInteger(MediaFormat.KEY_BIT_RATE, config.bitRate)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, INPUT_CHUNK_BYTES)
                    }
                    codec = MediaCodec.createEncoderByType(Mp4MuxerTrackPlanner.AAC_LC_MIME)
                    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    codec.start()
                    codecStarted = true

                    val activeCodec = codec ?: throw IOException("AAC encoder is unavailable.")
                    val bufferInfo = MediaCodec.BufferInfo()
                    val frameBytes = config.channelCount * 2
                    val validator = Pcm16ChunkSequenceValidator(
                        config.sampleRateHz, config.channelCount, STREAM_CHUNK_FRAMES
                    )
                    val timestampValidator = TrackTimestampValidator("streamed Hindi AAC")
                    var pendingInputIndex = -1
                    var pendingChunk: Pcm16AudioChunk? = null
                    var pendingChunkSampleOffset = 0
                    var inputEosQueued = false
                    var outputEos = false
                    var muxTrackIndex = -1

                    while (!outputEos) {
                        currentCoroutineContext().ensureActive()
                        if (!inputEosQueued) {
                            if (pendingInputIndex < 0) {
                                pendingInputIndex = activeCodec.dequeueInputBuffer(TIMEOUT_US)
                            }
                            if (pendingInputIndex >= 0) {
                                if (pendingChunk == null) {
                                    val received = withTimeoutOrNull(TIMEOUT_US / 1_000L) {
                                        chunks.receiveCatching()
                                    }
                                    if (received != null) {
                                        if (received.isClosed) {
                                            received.exceptionOrNull()?.let { throw it }
                                            require(validator.framesAccepted == totalFrames) {
                                                "PCM stream ended at ${validator.framesAccepted} frames; expected ${totalFrames}."
                                            }
                                            val input = activeCodec.getInputBuffer(pendingInputIndex)
                                                ?: throw IOException("AAC encoder input buffer is unavailable.")
                                            input.clear()
                                            val ptsUs = pcmFramePositionToUs(totalFrames, config.sampleRateHz)
                                            activeCodec.queueInputBuffer(
                                                pendingInputIndex, 0, 0, ptsUs,
                                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                            )
                                            pendingInputIndex = -1
                                            inputEosQueued = true
                                        } else {
                                            val next = received.getOrThrow()
                                            validator.accept(next)
                                            pendingChunk = next
                                            pendingChunkSampleOffset = 0
                                        }
                                    }
                                }
                                val chunk = pendingChunk
                                if (chunk != null) {
                                    val input = activeCodec.getInputBuffer(pendingInputIndex)
                                        ?: throw IOException("AAC encoder input buffer is unavailable.")
                                    input.clear()
                                    val availableSamples = input.remaining() / 2
                                    val remainingSamples = chunk.samples.size - pendingChunkSampleOffset
                                    val sampleCount = minOf(availableSamples, remainingSamples)
                                    val alignedCount = sampleCount - (sampleCount % config.channelCount)
                                    if (alignedCount <= 0) {
                                        throw IOException("AAC encoder input buffer cannot fit one complete PCM frame.")
                                    }
                                    val pcm = ByteBuffer.allocate(alignedCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                                    for (i in 0 until alignedCount) {
                                        pcm.putShort(chunk.samples[pendingChunkSampleOffset + i])
                                    }
                                    pcm.flip()
                                    input.put(pcm)
                                    val frameOffset = pendingChunkSampleOffset / config.channelCount
                                    val ptsFrame = chunk.startFrame + frameOffset
                                    val ptsUs = pcmFramePositionToUs(ptsFrame, config.sampleRateHz)
                                    activeCodec.queueInputBuffer(pendingInputIndex, 0, pcm.limit(), ptsUs, 0)
                                    pendingChunkSampleOffset += alignedCount
                                    pendingInputIndex = -1
                                    if (pendingChunkSampleOffset == chunk.samples.size) {
                                        pendingChunk = null
                                        pendingChunkSampleOffset = 0
                                    }
                                }
                            }
                        }

                        when (val outputIndex = activeCodec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)) {
                            MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                check(muxer == null) { "AAC encoder changed its output format more than once." }
                                muxer = MediaMuxer(
                                    descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                                )
                                muxTrackIndex = muxer.addTrack(activeCodec.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                            else -> if (outputIndex >= 0) {
                                try {
                                    val output = activeCodec.getOutputBuffer(outputIndex)
                                    if (bufferInfo.size > 0) {
                                        if (!muxerStarted || output == null) {
                                            throw IOException("AAC encoder produced data before its output format was ready.")
                                        }
                                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                            timestampValidator.accept(bufferInfo.presentationTimeUs)
                                            val sample = output.duplicate()
                                            sample.position(bufferInfo.offset)
                                            sample.limit(bufferInfo.offset + bufferInfo.size)
                                            val info = MediaCodec.BufferInfo().apply {
                                                set(0, bufferInfo.size, bufferInfo.presentationTimeUs, 0)
                                            }
                                            muxer?.writeSampleData(muxTrackIndex, sample, info)
                                                ?: throw IOException("AAC output muxer is unavailable.")
                                            encodedSamples++
                                        }
                                    }
                                    outputEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                                } finally {
                                    activeCodec.releaseOutputBuffer(outputIndex, false)
                                }
                            }
                        }
                    }
                    producer.join()
                } finally {
                    producer.cancel()
                    chunks.cancel()
                }
            }
            require(muxerStarted && encodedSamples > 0L) {
                "AAC streaming completed without producing audio samples."
            }
            AacEncodeResult(encodedSamples, totalFrames, config.sampleRateHz, config.channelCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error is IOException || error is IllegalArgumentException) throw error
            throw IOException("Could not stream mixed Hindi audio as AAC.", error)
        } finally {
            if (codecStarted) runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { descriptor.close() }
        }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
        private const val INPUT_CHUNK_BYTES = 64 * 1024
        private const val STREAM_CHUNK_FRAMES = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES
    }
}

data class AacEncodeResult(
    val encodedSamples: Long,
    val inputFrames: Long,
    val sampleRateHz: Int,
    val channelCount: Int
)

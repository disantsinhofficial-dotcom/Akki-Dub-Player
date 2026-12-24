package com.akki.dubplayer

import java.io.IOException

/**
 * Validates the contract consumed by a streaming PCM encoder.
 * Chunks must be contiguous, format-stable and bounded; no samples are retained.
 */
internal class Pcm16ChunkSequenceValidator(
    private val sampleRateHz: Int,
    private val channelCount: Int,
    private val maxChunkFrames: Int = Pcm16StreamingMixer.MAX_CHUNK_FRAMES
) {
    var framesAccepted: Long = 0L
        private set

    init {
        require(sampleRateHz in 8_000..192_000) { "PCM sample rate is outside the supported range." }
        require(channelCount in 1..2) { "PCM must be mono or stereo." }
        require(maxChunkFrames in 1..Pcm16StreamingMixer.MAX_CHUNK_FRAMES) {
            "PCM chunk limit is outside the safe range."
        }
    }

    @Throws(IOException::class)
    fun accept(chunk: Pcm16AudioChunk) {
        if (chunk.sampleRateHz != sampleRateHz || chunk.channelCount != channelCount) {
            throw IOException("PCM chunk format changed during streaming.")
        }
        if (chunk.frameCount > maxChunkFrames) {
            throw IOException("PCM chunk exceeds the configured frame limit.")
        }
        if (chunk.startFrame != framesAccepted) {
            throw IOException("PCM chunks must be contiguous and ordered.")
        }
        try {
            framesAccepted = Math.addExact(framesAccepted, chunk.frameCount.toLong())
        } catch (overflow: ArithmeticException) {
            throw IOException("PCM stream frame count overflowed.", overflow)
        }
    }
}

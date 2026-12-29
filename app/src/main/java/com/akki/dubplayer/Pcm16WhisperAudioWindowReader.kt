package com.akki.dubplayer

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Reads a bounded movie-audio interval from file-backed PCM16 and converts it
 * to the mono 16 kHz FloatArray expected by the offline Whisper recognizer.
 *
 * Resampling is linear and uses the absolute target sample timeline so
 * adjacent transcription windows retain stable timing without decoding the
 * movie again or loading the complete soundtrack into memory.
 */
class Pcm16WhisperAudioWindowReader(
    private val targetSampleRateHz: Int = WHISPER_SAMPLE_RATE_HZ
) {
    init {
        require(targetSampleRateHz == WHISPER_SAMPLE_RATE_HZ) {
            "Whisper audio must be resampled to 16 kHz."
        }
    }

    fun readWindow(
        store: Pcm16FileStore,
        startMs: Long,
        endMs: Long
    ): FloatArray {
        require(startMs >= 0L && endMs > startMs) { "Audio window must have a positive timeline." }

        val targetStart = Math.multiplyExact(startMs, targetSampleRateHz.toLong()) / 1_000L
        val targetEndNumerator = Math.multiplyExact(endMs, targetSampleRateHz.toLong())
        val targetEnd = ceilDiv(targetEndNumerator, 1_000L)
        require(targetEnd > targetStart) { "Audio window is shorter than one target sample." }

        val sourceRate = store.sampleRateHz.toLong()
        val sourceDurationNumerator = Math.multiplyExact(store.frameCount, 1_000L)
        require(Math.multiplyExact(endMs, sourceRate) <= sourceDurationNumerator) {
            "Audio window exceeds the stored PCM timeline."
        }

        val firstSourceFrame = targetStart * sourceRate / targetSampleRateHz
        val lastTargetSample = targetEnd - 1L
        val lastSourcePositionNumerator = Math.multiplyExact(lastTargetSample, sourceRate)
        val lastSourceFrame = lastSourcePositionNumerator / targetSampleRateHz
        val sourceFramesToRead = (lastSourceFrame - firstSourceFrame + 2L)
            .coerceAtMost(store.frameCount - firstSourceFrame)
        require(sourceFramesToRead > 0L && sourceFramesToRead <= Int.MAX_VALUE) {
            "Audio window is too large to process."
        }

        val source = store.readFrames(firstSourceFrame, sourceFramesToRead.toInt())
        val channels = store.channelCount
        val outputSize = (targetEnd - targetStart)
        require(outputSize <= Int.MAX_VALUE) { "Audio window is too large to process." }

        return FloatArray(outputSize.toInt()) { outputIndex ->
            val targetIndex = targetStart + outputIndex
            val sourcePositionNumerator = Math.multiplyExact(targetIndex, sourceRate)
            val sourceFrame = sourcePositionNumerator / targetSampleRateHz
            val fraction = (sourcePositionNumerator % targetSampleRateHz).toFloat() /
                targetSampleRateHz.toFloat()
            val localFrame = (sourceFrame - firstSourceFrame).toInt()
            val first = monoSample(source, localFrame, channels)
            val second = if (localFrame + 1 < source.size / channels) {
                monoSample(source, localFrame + 1, channels)
            } else first
            (first + (second - first) * fraction).coerceIn(-1f, 1f)
        }
    }

    private fun monoSample(samples: ShortArray, frame: Int, channels: Int): Float {
        var sum = 0f
        repeat(channels) { channel ->
            sum += samples[frame * channels + channel].toFloat() / Short.MAX_VALUE
        }
        return (sum / channels).coerceIn(-1f, 1f)
    }

    private fun ceilDiv(value: Long, divisor: Long): Long =
        floor(value.toDouble() / divisor).toLong().let { quotient ->
            if (quotient * divisor == value) quotient else quotient + 1L
        }

    companion object {
        const val WHISPER_SAMPLE_RATE_HZ = 16_000
    }
}

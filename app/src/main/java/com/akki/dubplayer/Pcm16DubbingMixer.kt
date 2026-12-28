package com.akki.dubplayer

import kotlin.math.ceil
import kotlin.math.roundToInt

/** Returns a dialogue window clipped to its declared timeline end. */
internal fun timelineBoundedDialogueWindow(
    sourceFrames: Long, playbackSpeed: Float, timelineStartMs: Long,
    timelineEndMs: Long, sampleRateHz: Int
): Pair<Long, Long> {
    require(sourceFrames > 0L)
    require(playbackSpeed.isFinite() && playbackSpeed >= 1f)
    require(timelineStartMs >= 0L && timelineEndMs > timelineStartMs)
    require(sampleRateHz > 0)
    val startFrame = Math.multiplyExact(timelineStartMs, sampleRateHz.toLong()) / 1_000L
    val endNumerator = Math.multiplyExact(timelineEndMs, sampleRateHz.toLong())
    val endFrameExclusive = endNumerator / 1_000L + if (endNumerator % 1_000L == 0L) 0L else 1L
    val sourceLimitedFrames = ceil(sourceFrames / playbackSpeed.toDouble()).toLong()
    val timelineLimitedFrames = (endFrameExclusive - startFrame).coerceAtLeast(0L)
    return startFrame to minOf(sourceLimitedFrames, timelineLimitedFrames)
}

/**
 * Calculates the exclusive output end frame using the same source-duration and
 * declared-timeline clipping rules as both PCM mixers. Export frame counts must
 * match the exact number of frames the producer will emit.
 */
internal fun timelineBoundedDialogueEndFrame(
    sourceFrames: Long,
    clip: DubbingRenderClip,
    sampleRateHz: Int
): Long {
    val (startFrame, outputFrames) = timelineBoundedDialogueWindow(
        sourceFrames = sourceFrames,
        playbackSpeed = clip.playbackSpeed,
        timelineStartMs = clip.timelineStartMs,
        timelineEndMs = clip.timelineEndMs,
        sampleRateHz = sampleRateHz
    )
    return Math.addExact(startFrame, outputFrames)
}

/** Decoded mono/stereo PCM16 samples for one generated Hindi dialogue. */
data class DecodedDialoguePcm(
    val dialogueId: String,
    val samples: ShortArray,
    val sampleRateHz: Int,
    val channelCount: Int
) {
    init {
        require(dialogueId.isNotBlank()) { "Dialogue ID must not be blank" }
        require(sampleRateHz > 0) { "Dialogue sample rate must be positive" }
        require(channelCount in 1..2) { "Dialogue audio must be mono or stereo" }
        require(samples.isNotEmpty() && samples.size % channelCount == 0) {
            "Dialogue PCM must contain complete non-empty audio frames"
        }
    }
}

/** Interleaved PCM16 output; channel count and sample rate match the input format. */
data class Pcm16MixResult(
    val samples: ShortArray,
    val sampleRateHz: Int,
    val channelCount: Int
)

/**
 * CPU PCM mixer for decoded source audio and generated Hindi speech.
 *
 * Inputs must already be decoded to signed PCM16 with the same sample rate and
 * channel count. The Android media layer is responsible for decoding/extracting
 * source audio and encoding/muxing the rendered result.
 */
object Pcm16DubbingMixer {
    fun mix(
        originalAudio: ShortArray,
        sampleRateHz: Int,
        channelCount: Int,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>,
        maxOutputBytes: Long = DEFAULT_MAX_OUTPUT_BYTES
    ): Pcm16MixResult {
        require(maxOutputBytes > 0L) { "Rendered PCM memory limit must be positive" }
        require(sampleRateHz > 0) { "Sample rate must be positive" }
        require(channelCount in 1..2) { "Only mono and stereo PCM are supported" }
        require(originalAudio.size % channelCount == 0) {
            "Original PCM sample count must align to channel count"
        }
        require(dialogueAudio.map { it.dialogueId }.distinct().size == dialogueAudio.size) {
            "Decoded dialogue IDs must be unique"
        }
        val audioById = dialogueAudio.associateBy { it.dialogueId }
        require(audioById.keys == manifest.clips.map { it.dialogueId }.toSet()) {
            "Decoded audio must match every render manifest clip exactly"
        }

        val prepared = manifest.clips.map { clip ->
            val decoded = audioById.getValue(clip.dialogueId)
            require(decoded.sampleRateHz == sampleRateHz) {
                "Dialogue sample rate must match the source audio: ${clip.dialogueId}"
            }
            require(decoded.channelCount == channelCount) {
                "Dialogue channel count must match the source audio: ${clip.dialogueId}"
            }
            val pcm = decoded.samples
            require(pcm.isNotEmpty() && pcm.size % channelCount == 0) {
                "Dialogue PCM must contain complete non-empty frames: ${clip.dialogueId}"
            }
            require(clip.timelineStartMs >= 0L && clip.timelineEndMs > clip.timelineStartMs) {
                "Dialogue timeline is invalid: ${clip.dialogueId}"
            }
            require(clip.playbackSpeed.isFinite() && clip.playbackSpeed >= 1f) {
                "Dialogue playback speed must be finite and at least 1.0"
            }
            require(clip.gain.isFinite() && clip.gain in 0f..2f) {
                "Dialogue gain must be between 0.0 and 2.0"
            }
            val sourceFrames = pcm.size / channelCount
            val (startFrame, outputFrames) = timelineBoundedDialogueWindow(
                sourceFrames.toLong(), clip.playbackSpeed, clip.timelineStartMs,
                clip.timelineEndMs, sampleRateHz
            )
            require(outputFrames > 0L) { "Dialogue output duration is invalid: ${clip.dialogueId}" }
            PreparedClip(clip, pcm, sourceFrames, outputFrames, startFrame, Math.addExact(startFrame, outputFrames))
        }

        val originalFrames = originalAudio.size / channelCount
        val totalFrames = maxOf(
            originalFrames.toLong(),
            prepared.maxOfOrNull { it.endFrame } ?: 0L
        )
        require(totalFrames <= Int.MAX_VALUE / channelCount) { "Rendered PCM is too large for an in-memory mix" }
        val outputBytes = Math.multiplyExact(Math.multiplyExact(totalFrames, channelCount.toLong()), 2L)
        require(outputBytes <= maxOutputBytes) {
            "Rendered PCM requires $outputBytes bytes, exceeding the configured memory limit of $maxOutputBytes bytes"
        }
        val output = ShortArray(totalFrames.toInt() * channelCount)

        for (frame in 0 until totalFrames.toInt()) {
            val timeMs = frame.toLong() * 1000L / sampleRateHz
            val duckGain = manifest.originalAudioDuckingWindows.firstOrNull {
                timeMs >= it.startMs && timeMs < it.endMs
            }?.gain ?: manifest.originalAudioBaseGain
            require(duckGain.isFinite() && duckGain in 0f..2f) {
                "Original audio mix gain is invalid"
            }

            for (channel in 0 until channelCount) {
                val outputIndex = frame * channelCount + channel
                var mixed = if (frame < originalFrames) {
                    originalAudio[outputIndex].toDouble() * duckGain
                } else 0.0

                prepared.forEach { item ->
                    val relativeFrame = frame.toLong() - item.startFrame
                    if (relativeFrame >= 0L && relativeFrame < item.outputFrames) {
                        val sourcePosition = relativeFrame.toDouble() * item.clip.playbackSpeed
                        val lower = sourcePosition.toInt().coerceAtMost(item.sourceFrames - 1)
                        val upper = (lower + 1).coerceAtMost(item.sourceFrames - 1)
                        val fraction = sourcePosition - lower
                        val lowerSample = item.samples[lower * channelCount + channel].toDouble()
                        val upperSample = item.samples[upper * channelCount + channel].toDouble()
                        val interpolated = lowerSample + (upperSample - lowerSample) * fraction
                        mixed += interpolated * item.clip.gain
                    }
                }
                output[outputIndex] = mixed.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return Pcm16MixResult(output, sampleRateHz, channelCount)
    }

    private const val DEFAULT_MAX_OUTPUT_BYTES = 256L * 1024L * 1024L

    private data class PreparedClip(
        val clip: DubbingRenderClip,
        val samples: ShortArray,
        val sourceFrames: Int,
        val outputFrames: Long,
        val startFrame: Long,
        val endFrame: Long
    )
}

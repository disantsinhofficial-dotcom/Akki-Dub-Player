package com.akki.dubplayer

import kotlin.math.ceil
import kotlin.math.roundToInt

/** A bounded, interleaved PCM16 output block. [startFrame] is its absolute timeline position. */
data class Pcm16AudioChunk(
    val startFrame: Long,
    val samples: ShortArray,
    val sampleRateHz: Int,
    val channelCount: Int
) {
    init {
        require(startFrame >= 0L)
        require(sampleRateHz > 0)
        require(channelCount in 1..2)
        require(samples.isNotEmpty() && samples.size % channelCount == 0)
    }

    val frameCount: Int get() = samples.size / channelCount
}

/**
 * Bounded-memory mixer. The source reader supplies only the requested source
 * window; the sink receives at most [chunkFrames] output frames at a time.
 *
 * Dialogue PCM is currently supplied as decoded clips. A file-backed dialogue
 * source can replace that input without changing the chunk/timeline contract.
 */
object Pcm16StreamingMixer {
    suspend fun mixToChunks(
        originalFrameCount: Long,
        sampleRateHz: Int,
        channelCount: Int,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>,
        chunkFrames: Int = DEFAULT_CHUNK_FRAMES,
        readOriginal: suspend (startFrame: Long, frameCount: Int) -> ShortArray,
        emit: suspend (Pcm16AudioChunk) -> Unit
    ): Long {
        require(originalFrameCount >= 0L) { "Original frame count cannot be negative" }
        require(sampleRateHz > 0 && sampleRateHz <= 192_000) { "Sample rate must be positive and no greater than 192 kHz" }
        require(channelCount in 1..2) { "Only mono and stereo PCM are supported" }
        require(chunkFrames in 1..MAX_CHUNK_FRAMES) { "PCM chunk size is outside the safe range" }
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
            require(clip.timelineStartMs >= 0L && clip.timelineEndMs > clip.timelineStartMs) {
                "Dialogue timeline is invalid: ${clip.dialogueId}"
            }
            require(clip.playbackSpeed.isFinite() && clip.playbackSpeed >= 1f) {
                "Dialogue playback speed must be finite and at least 1.0"
            }
            require(clip.gain.isFinite() && clip.gain in 0f..2f) {
                "Dialogue gain must be between 0.0 and 2.0"
            }
            val sourceFrames = decoded.samples.size / channelCount
            val outputFrames = ceil(sourceFrames / clip.playbackSpeed.toDouble()).toLong()
            val startFrame = Math.multiplyExact(clip.timelineStartMs, sampleRateHz.toLong()) / 1_000L
            val endFrame = Math.addExact(startFrame, outputFrames)
            require(outputFrames > 0L && clip.timelineEndMs >= clip.timelineStartMs) {
                "Dialogue output duration is invalid: ${clip.dialogueId}"
            }
            PreparedClip(clip, decoded.samples, sourceFrames, outputFrames, startFrame, endFrame)
        }

        val totalFrames = maxOf(
            originalFrameCount,
            prepared.maxOfOrNull { it.endFrame } ?: 0L
        )
        val scratch = ShortArray(Math.multiplyExact(chunkFrames, channelCount))
        var offset = 0L
        while (offset < totalFrames) {
            val count = minOf(chunkFrames.toLong(), totalFrames - offset).toInt()
            val sourceCount = if (offset >= originalFrameCount) 0 else
                minOf(count.toLong(), originalFrameCount - offset).toInt()
            val source = if (sourceCount == 0) ShortArray(0) else readOriginal(offset, sourceCount)
            require(source.size == sourceCount * channelCount) {
                "Source reader returned an incomplete or oversized PCM chunk"
            }
            val output = ShortArray(count * channelCount)
            for (localFrame in 0 until count) {
                val frame = offset + localFrame
                val timeMs = frame * 1_000L / sampleRateHz
                val duckGain = manifest.originalAudioDuckingWindows.firstOrNull {
                    timeMs >= it.startMs && timeMs < it.endMs
                }?.gain ?: manifest.originalAudioBaseGain
                require(duckGain.isFinite() && duckGain in 0f..2f) {
                    "Original audio mix gain is invalid"
                }
                for (channel in 0 until channelCount) {
                    val sourceIndex = localFrame * channelCount + channel
                    var mixed = if (localFrame < sourceCount) source[sourceIndex].toDouble() * duckGain else 0.0
                    prepared.forEach { item ->
                        val relative = frame - item.startFrame
                        if (relative >= 0L && relative < item.outputFrames) {
                            val position = relative.toDouble() * item.clip.playbackSpeed
                            val lower = position.toInt().coerceAtMost(item.sourceFrames - 1)
                            val upper = (lower + 1).coerceAtMost(item.sourceFrames - 1)
                            val fraction = position - lower
                            val a = item.samples[lower * channelCount + channel].toDouble()
                            val b = item.samples[upper * channelCount + channel].toDouble()
                            mixed += (a + (b - a) * fraction) * item.clip.gain
                        }
                    }
                    output[sourceIndex] = mixed.roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
            }
            emit(Pcm16AudioChunk(offset, output, sampleRateHz, channelCount))
            offset += count
        }
        return totalFrames
    }

    /** Streams from file-backed source and dialogue PCM stores without retaining clip samples in RAM. */
    suspend fun mixFileStoresToChunks(
        original: Pcm16FileStore,
        manifest: DubbingRenderManifest,
        dialogueStores: Map<String, Pcm16FileStore>,
        chunkFrames: Int = DEFAULT_CHUNK_FRAMES,
        emit: suspend (Pcm16AudioChunk) -> Unit
    ): Long {
        require(chunkFrames in 1..MAX_CHUNK_FRAMES) { "PCM chunk size is outside the safe range" }
        require(dialogueStores.keys == manifest.clips.map { it.dialogueId }.toSet()) {
            "File-backed dialogue stores must match every render manifest clip exactly"
        }
        val sampleRateHz = original.sampleRateHz
        val channelCount = original.channelCount
        val prepared = manifest.clips.map { clip ->
            val store = dialogueStores.getValue(clip.dialogueId)
            require(store.sampleRateHz == sampleRateHz && store.channelCount == channelCount) {
                "Dialogue PCM format must match source audio: ${clip.dialogueId}"
            }
            require(clip.timelineStartMs >= 0L && clip.timelineEndMs > clip.timelineStartMs)
            require(clip.playbackSpeed.isFinite() && clip.playbackSpeed >= 1f)
            require(clip.gain.isFinite() && clip.gain in 0f..2f)
            val outputFrames = ceil(store.frameCount / clip.playbackSpeed.toDouble()).toLong()
            val startFrame = Math.multiplyExact(clip.timelineStartMs, sampleRateHz.toLong()) / 1_000L
            val endFrame = Math.addExact(startFrame, outputFrames)
            require(outputFrames > 0L && clip.timelineEndMs >= clip.timelineStartMs)
            FilePreparedClip(clip, store, store.frameCount, outputFrames, startFrame, endFrame)
        }
        val totalFrames = maxOf(original.frameCount, prepared.maxOfOrNull { it.endFrame } ?: 0L)
        var offset = 0L
        while (offset < totalFrames) {
            val count = minOf(chunkFrames.toLong(), totalFrames - offset).toInt()
            val sourceCount = if (offset >= original.frameCount) 0 else
                minOf(count.toLong(), original.frameCount - offset).toInt()
            val source = if (sourceCount == 0) ShortArray(0) else original.readFrames(offset, sourceCount)
            val clipWindows = prepared.map { item ->
                val firstRelative = maxOf(0L, offset - item.startFrame)
                val lastRelative = minOf(item.outputFrames - 1L, offset + count - 1L - item.startFrame)
                if (firstRelative > lastRelative || item.outputFrames <= 0L) {
                    FileClipWindow(item, 0L, ShortArray(0))
                } else {
                    val firstSource = (firstRelative.toDouble() * item.clip.playbackSpeed).toLong()
                        .coerceIn(0L, item.sourceFrames - 1L)
                    val lastSource = (lastRelative.toDouble() * item.clip.playbackSpeed).toLong()
                        .coerceIn(0L, item.sourceFrames - 1L)
                    val endSourceExclusive = minOf(item.sourceFrames, lastSource + 2L)
                    val readCount = (endSourceExclusive - firstSource).toInt()
                    FileClipWindow(item, firstSource, item.store.readFrames(firstSource, readCount))
                }
            }
            val output = ShortArray(count * channelCount)
            for (localFrame in 0 until count) {
                val frame = offset + localFrame
                val timeMs = frame * 1_000L / sampleRateHz
                val duckGain = manifest.originalAudioDuckingWindows.firstOrNull {
                    timeMs >= it.startMs && timeMs < it.endMs
                }?.gain ?: manifest.originalAudioBaseGain
                require(duckGain.isFinite() && duckGain in 0f..2f)
                for (channel in 0 until channelCount) {
                    val sourceIndex = localFrame * channelCount + channel
                    var mixed = if (localFrame < sourceCount) source[sourceIndex].toDouble() * duckGain else 0.0
                    clipWindows.forEach { window ->
                        val relative = frame - window.item.startFrame
                        if (relative >= 0L && relative < window.item.outputFrames && window.samples.isNotEmpty()) {
                            val position = relative.toDouble() * window.item.clip.playbackSpeed
                            val lowerAbsolute = position.toLong().coerceAtMost(window.item.sourceFrames - 1L)
                            val upperAbsolute = (lowerAbsolute + 1L).coerceAtMost(window.item.sourceFrames - 1L)
                            val lower = (lowerAbsolute - window.firstSourceFrame).toInt()
                            val upper = (upperAbsolute - window.firstSourceFrame).toInt()
                            val fraction = position - lowerAbsolute
                            val a = window.samples[lower * channelCount + channel].toDouble()
                            val b = window.samples[upper * channelCount + channel].toDouble()
                            mixed += (a + (b - a) * fraction) * window.item.clip.gain
                        }
                    }
                    output[sourceIndex] = mixed.roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
            }
            emit(Pcm16AudioChunk(offset, output, sampleRateHz, channelCount))
            offset += count
        }
        return totalFrames
    }

    private data class FilePreparedClip(
        val clip: DubbingRenderClip,
        val store: Pcm16FileStore,
        val sourceFrames: Long,
        val outputFrames: Long,
        val startFrame: Long,
        val endFrame: Long
    )

    private data class FileClipWindow(
        val item: FilePreparedClip,
        val firstSourceFrame: Long,
        val samples: ShortArray
    )

    private data class PreparedClip(
        val clip: DubbingRenderClip,
        val samples: ShortArray,
        val sourceFrames: Int,
        val outputFrames: Long,
        val startFrame: Long,
        val endFrame: Long
    )

    const val DEFAULT_CHUNK_FRAMES = 8_192
    const val MAX_CHUNK_FRAMES = 32_768
}

package com.akki.dubplayer

/**
 * Plans overlapping audio windows for speech recognition.
 *
 * Overlap keeps words at chunk boundaries from being clipped. Returned timestamps
 * are absolute movie timestamps, while each engine request receives a local window.
 */
data class AudioChunkWindow(
    val index: Int,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = endMs - startMs

    fun toAbsoluteTimestamp(localTimestampMs: Long): Long? {
        if (localTimestampMs < 0L || localTimestampMs > durationMs) return null
        return startMs + localTimestampMs
    }
}

object AudioChunkPlanner {
    fun plan(
        durationMs: Long,
        chunkDurationMs: Long = 30_000L,
        overlapMs: Long = 1_000L
    ): List<AudioChunkWindow> {
        require(durationMs >= 0L) { "Audio duration cannot be negative" }
        require(chunkDurationMs > 0L) { "Chunk duration must be positive" }
        require(overlapMs >= 0L) { "Overlap cannot be negative" }
        require(overlapMs < chunkDurationMs) { "Overlap must be shorter than a chunk" }
        if (durationMs == 0L) return emptyList()

        val windows = mutableListOf<AudioChunkWindow>()
        var start = 0L
        var index = 0
        while (start < durationMs) {
            val end = minOf(durationMs, start + chunkDurationMs)
            windows += AudioChunkWindow(index = index, startMs = start, endMs = end)
            if (end == durationMs) break
            start = end - overlapMs
            index++
        }
        return windows
    }
}

/** Converts a chunk-local recognition result into the movie's timeline. */
object TranscriptionTimeline {
    fun toAbsoluteSegment(
        window: AudioChunkWindow,
        localStartMs: Long,
        localEndMs: Long,
        text: String,
        confidence: Float? = null
    ): TranscribedDialogue? {
        if (text.isBlank() || localStartMs < 0L || localEndMs <= localStartMs) return null
        if (localEndMs > window.durationMs) return null
        if (confidence != null && (confidence < 0f || confidence > 1f)) return null

        return TranscribedDialogue(
            startMs = window.startMs + localStartMs,
            endMs = window.startMs + localEndMs,
            text = text.trim(),
            confidence = confidence
        )
    }
}

data class TranscribedDialogue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val confidence: Float? = null
)

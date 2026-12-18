package com.akki.dubplayer

/**
 * Maps the video clock to the external dubbing-audio clock.
 * Positive delay means the dubbing audio should start later;
 * negative delay means it should be advanced.
 */
internal object AudioSyncMath {
    fun targetAudioPositionMs(videoPositionMs: Long, delayMs: Int): Long =
        (videoPositionMs - delayMs.toLong()).coerceAtLeast(0L)

    fun shouldWaitForDelayedAudio(videoPositionMs: Long, delayMs: Int): Boolean =
        delayMs > 0 && videoPositionMs < delayMs.toLong()

    fun isPastAudioEnd(targetAudioPositionMs: Long, audioDurationMs: Long): Boolean =
        audioDurationMs >= 0L && targetAudioPositionMs >= audioDurationMs

    fun needsCorrection(videoPositionMs: Long, audioPositionMs: Long, delayMs: Int, toleranceMs: Long = 350L): Boolean {
        if (shouldWaitForDelayedAudio(videoPositionMs, delayMs)) return false
        val target = targetAudioPositionMs(videoPositionMs, delayMs)
        return kotlin.math.abs(target - audioPositionMs) > toleranceMs
    }
}

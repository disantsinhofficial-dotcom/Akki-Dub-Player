package com.akki.dubplayer

/**
 * Validates presentation timestamps independently for each encoded track.
 * Equal timestamps are allowed; timestamps must never move backwards.
 */
internal class TrackTimestampValidator(private val trackLabel: String) {
    private var previousUs: Long = -1L

    fun accept(timestampUs: Long): Long {
        require(timestampUs >= 0L) {
            "$trackLabel contains a sample with a negative presentation timestamp."
        }
        require(timestampUs >= previousUs) {
            "$trackLabel sample timestamps are not in nondecreasing order."
        }
        previousUs = timestampUs
        return timestampUs
    }
}

/**
 * Converts a non-negative PCM frame position to microseconds without allowing
 * Long multiplication overflow to silently wrap an AAC presentation timestamp.
 */
internal fun pcmFramePositionToUs(framePosition: Long, sampleRateHz: Int): Long {
    require(framePosition >= 0L) { "PCM frame position must not be negative." }
    require(sampleRateHz in 8_000..96_000) { "PCM sample rate is unsupported." }
    return Math.multiplyExact(framePosition, 1_000_000L) / sampleRateHz
}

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

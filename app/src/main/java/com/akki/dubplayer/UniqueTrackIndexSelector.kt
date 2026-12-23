package com.akki.dubplayer

/**
 * Selects exactly one track matching a predicate. Ambiguous containers are
 * rejected rather than silently choosing the first matching stream.
 */
internal object UniqueTrackIndexSelector {
    fun select(trackCount: Int, mimeAt: (Int) -> String?, matches: (String) -> Boolean): Int {
        require(trackCount >= 0) { "Track count cannot be negative." }
        val matchesFound = (0 until trackCount).filter { index ->
            mimeAt(index)?.let(matches) == true
        }
        require(matchesFound.size == 1) {
            "Exactly one matching media track is required; found ${matchesFound.size}."
        }
        return matchesFound.single()
    }
}

package com.akki.dubplayer

import java.util.Locale

/** Shared SRT/WebVTT timestamp shifting used by playback and subtitle export. */
object SubtitleTiming {
    private val timestamp = Regex("""(?<![\\d:])(?:(\\d{2,}):)?(\\d{2}):(\\d{2})[,.](\\d{3})(?!\\d)""")

    fun shiftText(content: String, offsetMs: Int): String = timestamp.replace(content) { match ->
        val parts = match.groupValues
        val hadHours = parts[1].isNotEmpty()
        val hours = parts[1].toLongOrNull() ?: 0L
        val minutes = parts[2].toLong()
        val seconds = parts[3].toLong()
        val millis = parts[4].toLong()
        require(minutes in 0L..59L && seconds in 0L..59L && millis in 0L..999L) {
            "Subtitle timestamp is invalid"
        }
        val totalSeconds = Math.addExact(Math.addExact(Math.multiplyExact(hours, 3600L), minutes * 60L), seconds)
        val originalMs = Math.addExact(Math.multiplyExact(totalSeconds, 1000L), millis)
        val total = if (offsetMs < 0 && originalMs < -offsetMs.toLong()) 0L
            else Math.addExact(originalMs, offsetMs.toLong())
        val outHours = total / 3_600_000L
        val outMinutes = total / 60_000L % 60L
        val outSeconds = total / 1_000L % 60L
        val outMillis = total % 1_000L
        val separator = if (match.value.contains(',')) "," else "."
        if (hadHours || outHours > 0L) {
            String.format(Locale.ROOT, "%02d:%02d:%02d%s%03d", outHours, outMinutes, outSeconds, separator, outMillis)
        } else {
            String.format(Locale.ROOT, "%02d:%02d%s%03d", outMinutes, outSeconds, separator, outMillis)
        }
    }
}
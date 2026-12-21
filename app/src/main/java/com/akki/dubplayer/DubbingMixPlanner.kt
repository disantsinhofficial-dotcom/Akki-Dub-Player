package com.akki.dubplayer

/** Policy for the source video's already-mixed audio track beneath Hindi dialogue. */
enum class OriginalAudioMixMode { KEEP, DUCK, MUTE }

/** Gain values are linear multipliers; 1.0 is the source level. */
data class DubbingMixSettings(
    val originalAudioMode: OriginalAudioMixMode = OriginalAudioMixMode.DUCK,
    val originalAudioGain: Float = 1f,
    val duckedOriginalAudioGain: Float = 0.18f,
    val hindiDialogueGain: Float = 1f
) {
    init {
        require(originalAudioGain.isFinite() && originalAudioGain in 0f..2f) {
            "Original audio gain must be between 0.0 and 2.0"
        }
        require(duckedOriginalAudioGain.isFinite() &&
            duckedOriginalAudioGain in 0f..originalAudioGain) {
            "Ducked audio gain must be between 0.0 and the original audio gain"
        }
        require(hindiDialogueGain.isFinite() && hindiDialogueGain in 0f..2f) {
            "Hindi dialogue gain must be between 0.0 and 2.0"
        }
    }
}

/** One Hindi clip's placement and output gain on the movie timeline. */
data class DubbingDialogueMix(
    val dialogueId: String,
    val startMs: Long,
    val endMs: Long,
    val gain: Float
)

/** Time range in which the source video's mixed audio should be ducked. */
data class OriginalAudioDuckingWindow(
    val startMs: Long,
    val endMs: Long,
    val gain: Float
)

/**
 * Provider- and renderer-neutral mix instructions.
 *
 * This plans gain and timing only. It does not render audio or separate background
 * music from dialogue already mixed into the source video's audio track.
 */
data class DubbingMixPlan(
    val dialogue: List<DubbingDialogueMix>,
    val originalAudioBaseGain: Float,
    val originalAudioDuckingWindows: List<OriginalAudioDuckingWindow>
)

/** Builds a deterministic timeline mix plan from generated Hindi dialogue placements. */
object DubbingMixPlanner {
    fun plan(
        alignments: List<SpeechAudioAlignment>,
        settings: DubbingMixSettings = DubbingMixSettings()
    ): DubbingMixPlan {
        require(alignments.map { it.dialogueId }.distinct().size == alignments.size) {
            "Dialogue alignment IDs must be unique"
        }
        alignments.forEach { alignment ->
            require(alignment.dialogueId.isNotBlank()) { "Dialogue ID is required" }
            require(alignment.startMs >= 0L && alignment.endMs > alignment.startMs) {
                "Dialogue alignment contains invalid timing"
            }
            require(alignment.audioDurationMs > 0L &&
                alignment.audioDurationMs == alignment.endMs - alignment.startMs) {
                "Dialogue audio duration must match its timeline placement"
            }
        }

        val dialogue = alignments.sortedWith(
            compareBy<SpeechAudioAlignment> { it.startMs }.thenBy { it.dialogueId }
        ).map {
            DubbingDialogueMix(
                dialogueId = it.dialogueId,
                startMs = it.startMs,
                endMs = it.endMs,
                gain = settings.hindiDialogueGain
            )
        }

        val baseGain = when (settings.originalAudioMode) {
            OriginalAudioMixMode.MUTE -> 0f
            OriginalAudioMixMode.KEEP, OriginalAudioMixMode.DUCK -> settings.originalAudioGain
        }
        val duckingWindows = if (settings.originalAudioMode != OriginalAudioMixMode.DUCK) {
            emptyList()
        } else {
            mergeDialogueWindows(dialogue).map {
                OriginalAudioDuckingWindow(
                    startMs = it.first,
                    endMs = it.second,
                    gain = settings.duckedOriginalAudioGain
                )
            }
        }
        return DubbingMixPlan(dialogue, baseGain, duckingWindows)
    }

    private fun mergeDialogueWindows(dialogue: List<DubbingDialogueMix>): List<Pair<Long, Long>> {
        if (dialogue.isEmpty()) return emptyList()
        val merged = mutableListOf<Pair<Long, Long>>()
        dialogue.forEach { clip ->
            val previous = merged.lastOrNull()
            if (previous != null && clip.startMs <= previous.second) {
                merged[merged.lastIndex] = previous.first to maxOf(previous.second, clip.endMs)
            } else {
                merged += clip.startMs to clip.endMs
            }
        }
        return merged
    }
}

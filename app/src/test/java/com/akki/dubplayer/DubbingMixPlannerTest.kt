package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DubbingMixPlannerTest {
    private fun clip(id: String, start: Long, end: Long) = SpeechAudioAlignment(
        dialogueId = id,
        startMs = start,
        endMs = end,
        audioDurationMs = end - start,
        overlapsNextDialogue = false
    )

    @Test fun createsDialogueMixEntriesInTimelineOrder() {
        val plan = DubbingMixPlanner.plan(listOf(clip("b", 2000, 2600), clip("a", 0, 1000)))
        assertEquals(listOf("a", "b"), plan.dialogue.map { it.dialogueId })
        assertEquals(1f, plan.dialogue.first().gain)
    }

    @Test fun ducksOriginalAudioDuringHindiDialogueAndMergesOverlaps() {
        val plan = DubbingMixPlanner.plan(
            listOf(clip("a", 0, 1000), clip("b", 800, 1500), clip("c", 2000, 2500)),
            DubbingMixSettings(
                originalAudioMode = OriginalAudioMixMode.DUCK,
                originalAudioGain = 1f,
                duckedOriginalAudioGain = 0.2f,
                hindiDialogueGain = 1.1f
            )
        )
        assertEquals(1f, plan.originalAudioBaseGain)
        assertEquals(2, plan.originalAudioDuckingWindows.size)
        assertEquals(0L, plan.originalAudioDuckingWindows[0].startMs)
        assertEquals(1500L, plan.originalAudioDuckingWindows[0].endMs)
        assertEquals(0.2f, plan.originalAudioDuckingWindows[0].gain)
        assertEquals(1.1f, plan.dialogue.first().gain)
    }

    @Test fun keepModeDoesNotCreateDuckingWindows() {
        val plan = DubbingMixPlanner.plan(
            listOf(clip("a", 100, 500)),
            DubbingMixSettings(originalAudioMode = OriginalAudioMixMode.KEEP, originalAudioGain = 0.7f)
        )
        assertEquals(0.7f, plan.originalAudioBaseGain)
        assertTrue(plan.originalAudioDuckingWindows.isEmpty())
    }

    @Test fun muteModeSetsOriginalAudioGainToZero() {
        val plan = DubbingMixPlanner.plan(
            listOf(clip("a", 100, 500)),
            DubbingMixSettings(originalAudioMode = OriginalAudioMixMode.MUTE)
        )
        assertEquals(0f, plan.originalAudioBaseGain)
        assertTrue(plan.originalAudioDuckingWindows.isEmpty())
    }

    @Test fun emptyDialogueProducesNoDuckingWindows() {
        val plan = DubbingMixPlanner.plan(emptyList())
        assertTrue(plan.dialogue.isEmpty())
        assertTrue(plan.originalAudioDuckingWindows.isEmpty())
    }

    @Test fun rejectsDuplicateDialogueIds() {
        try {
            DubbingMixPlanner.plan(listOf(clip("a", 0, 100), clip("a", 200, 300)))
            fail("Expected duplicate dialogue IDs to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsInvalidDialogueTimingAndDuration() {
        try {
            DubbingMixPlanner.plan(listOf(clip("a", 100, 100)))
            fail("Expected invalid timing to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsInvalidGainSettings() {
        try {
            DubbingMixSettings(duckedOriginalAudioGain = 1.5f)
            fail("Expected ducked gain above source gain to be rejected")
        } catch (_: IllegalArgumentException) { }
    }
}

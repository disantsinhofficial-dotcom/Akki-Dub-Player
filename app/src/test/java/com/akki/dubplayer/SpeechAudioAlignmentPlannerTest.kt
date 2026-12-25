package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpeechAudioAlignmentPlannerTest {
    private val voice = HindiVoiceProfile("hi-1", "provider", "hi-IN")
    private fun request(id: String, start: Long, end: Long) =
        VoiceGenerationRequest(id, start, end, "नमस्ते", "speaker-1", voice)

    @Test fun placesClipsAtOriginalDialogueStartTimes() {
        val result = SpeechAudioAlignmentPlanner.plan(
            listOf(request("a", 1000, 2500), request("b", 3000, 4500)),
            listOf(SpeechSynthesisResponse("b", "file://b", 900), SpeechSynthesisResponse("a", "file://a", 1000))
        )
        assertEquals(listOf("a", "b"), result.alignments.map { it.dialogueId })
        assertEquals(1000L, result.alignments.first().startMs)
        assertEquals(2000L, result.alignments.first().endMs)
        assertTrue(result.overlongDialogueIds.isEmpty())
    }

    @Test fun reportsAudioLongerThanItsDialogueSlot() {
        val result = SpeechAudioAlignmentPlanner.plan(
            listOf(request("a", 0, 1000)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1200))
        )
        assertEquals(listOf("a"), result.overlongDialogueIds)
    }

    @Test fun reportsOverlapWithNextDialogue() {
        val result = SpeechAudioAlignmentPlanner.plan(
            listOf(request("a", 0, 1500), request("b", 1200, 2000)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1400), SpeechSynthesisResponse("b", "file://b", 500))
        )
        assertEquals(listOf("a"), result.overlapDialogueIds)
        assertTrue(result.alignments.first().overlapsNextDialogue)
    }

    @Test fun rejectsMissingGeneratedClip() {
        try {
            SpeechAudioAlignmentPlanner.plan(listOf(request("a", 0, 1000)), emptyList())
            fail("Expected missing audio to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsDuplicateGeneratedClipIds() {
        try {
            SpeechAudioAlignmentPlanner.plan(
                listOf(request("a", 0, 1000)),
                listOf(SpeechSynthesisResponse("a", "file://a", 500), SpeechSynthesisResponse("a", "file://a2", 600))
            )
            fail("Expected duplicate generated audio IDs to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun allowsToleranceAtDialogueBoundary() {
        val result = SpeechAudioAlignmentPlanner.plan(
            listOf(request("a", 0, 1000), request("b", 1000, 2000)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1080), SpeechSynthesisResponse("b", "file://b", 500)),
            toleranceMs = 80
        )
        assertFalse(result.alignments.first().overlapsNextDialogue)
        assertTrue(result.overlapDialogueIds.isEmpty())
    }
    @Test fun rejectsZeroDurationGeneratedAudio() {
        try {
            SpeechAudioAlignmentPlanner.plan(
                listOf(request("a", 0, 1000)),
                listOf(SpeechSynthesisResponse("a", "file://a", 0))
            )
            fail("Expected zero-duration audio to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsTimelineEndOverflow() {
        try {
            SpeechAudioAlignmentPlanner.plan(
                listOf(request("a", Long.MAX_VALUE - 10, Long.MAX_VALUE)),
                listOf(SpeechSynthesisResponse("a", "file://a", 20))
            )
            fail("Expected timeline overflow to be rejected")
        } catch (_: ArithmeticException) { }
    }

    @Test fun usesDialogueIdAsStableTieBreakerForSameStartTime() {
        val result = SpeechAudioAlignmentPlanner.plan(
            listOf(request("z", 0, 1000), request("a", 0, 1000)),
            listOf(SpeechSynthesisResponse("z", "file://z", 100), SpeechSynthesisResponse("a", "file://a", 100))
        )
        assertEquals(listOf("a", "z"), result.alignments.map { it.dialogueId })
    }

}


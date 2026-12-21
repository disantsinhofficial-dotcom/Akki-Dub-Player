package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpeechPlaybackFitPlannerTest {
    private val voice = HindiVoiceProfile("hi-1", "provider", "hi-IN")
    private fun req(id: String, start: Long, end: Long) =
        VoiceGenerationRequest(id, start, end, "नमस्ते", "speaker", voice)

    @Test fun recommendsNormalSpeedWhenClipFits() {
        val result = SpeechPlaybackFitPlanner.plan(
            listOf(req("a", 0, 2000)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1500))
        ).single()
        assertEquals(1.0f, result.recommendedSpeed, 0.001f)
        assertTrue(result.fitsWithinLimits)
    }

    @Test fun recommendsBoundedAccelerationForSlightlyLongClip() {
        val result = SpeechPlaybackFitPlanner.plan(
            listOf(req("a", 0, 1000)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1100))
        ).single()
        assertEquals(1.1f, result.recommendedSpeed, 0.001f)
        assertTrue(result.fitsWithinLimits)
    }

    @Test fun flagsClipThatWouldNeedExcessiveAcceleration() {
        val result = SpeechPlaybackFitPlanner.plan(
            listOf(req("a", 0, 1000)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1500))
        ).single()
        assertEquals(1.25f, result.recommendedSpeed, 0.001f)
        assertFalse(result.fitsWithinLimits)
    }

    @Test fun usesNextDialogueAsEarlierSlotBoundary() {
        val result = SpeechPlaybackFitPlanner.plan(
            listOf(req("a", 0, 2000), req("b", 1200, 2500)),
            listOf(SpeechSynthesisResponse("a", "file://a", 1320), SpeechSynthesisResponse("b", "file://b", 800))
        )
        assertEquals(1200L, result.first().availableSlotMs)
        assertEquals(1.1f, result.first().recommendedSpeed, 0.001f)
    }

    @Test fun rejectsMissingAudio() {
        try {
            SpeechPlaybackFitPlanner.plan(listOf(req("a", 0, 1000)), emptyList())
            fail("Expected missing audio to fail")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsInvalidSpeedLimit() {
        try {
            SpeechPlaybackFitPlanner.plan(
                listOf(req("a", 0, 1000)),
                listOf(SpeechSynthesisResponse("a", "file://a", 500)),
                maxSpeed = 0.9f
            )
            fail("Expected invalid speed limit to fail")
        } catch (_: IllegalArgumentException) { }
    }
}

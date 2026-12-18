package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSyncMathTest {
    @Test fun positiveDelayStartsAfterDelayAndMapsClock() {
        assertTrue(AudioSyncMath.shouldWaitForDelayedAudio(499, 500))
        assertFalse(AudioSyncMath.shouldWaitForDelayedAudio(500, 500))
        assertEquals(0L, AudioSyncMath.targetAudioPositionMs(300, 500))
        assertEquals(700L, AudioSyncMath.targetAudioPositionMs(1200, 500))
    }

    @Test fun negativeDelayAdvancesExternalAudioClock() {
        assertFalse(AudioSyncMath.shouldWaitForDelayedAudio(0, -750))
        assertEquals(750L, AudioSyncMath.targetAudioPositionMs(0, -750))
        assertEquals(1750L, AudioSyncMath.targetAudioPositionMs(1000, -750))
    }

    @Test fun externalAudioStopsAtItsEndInsteadOfRepeatedlySeeking() {
        assertFalse(AudioSyncMath.isPastAudioEnd(4999, 5000))
        assertTrue(AudioSyncMath.isPastAudioEnd(5000, 5000))
        assertTrue(AudioSyncMath.isPastAudioEnd(5200, 5000))
        assertFalse(AudioSyncMath.isPastAudioEnd(5200, -1)) // unknown duration
    }

    @Test fun driftCorrectionUsesTolerance() {
        assertFalse(AudioSyncMath.needsCorrection(1000, 800, 0, 350))
        assertTrue(AudioSyncMath.needsCorrection(1000, 600, 0, 350))
        assertFalse(AudioSyncMath.needsCorrection(200, 0, 500, 100))
    }
}

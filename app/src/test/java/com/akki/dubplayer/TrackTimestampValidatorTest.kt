package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTimestampValidatorTest {
    @Test fun acceptsIncreasingAndEqualTimestamps() {
        val validator = TrackTimestampValidator("video")
        assertEquals(0L, validator.accept(0L))
        assertEquals(33_333L, validator.accept(33_333L))
        assertEquals(33_333L, validator.accept(33_333L))
        assertEquals(66_666L, validator.accept(66_666L))
    }

    @Test fun rejectsNegativeTimestamp() {
        val validator = TrackTimestampValidator("Hindi audio")
        assertTrue(runCatching { validator.accept(-1L) }.isFailure)
    }

    @Test fun rejectsTimestampMovingBackwards() {
        val validator = TrackTimestampValidator("video")
        validator.accept(100_000L)
        assertTrue(runCatching { validator.accept(99_999L) }.isFailure)
    }

    @Test fun validatorsKeepTrackStateIndependent() {
        val video = TrackTimestampValidator("video")
        val audio = TrackTimestampValidator("Hindi audio")
        video.accept(500_000L)
        assertEquals(100_000L, audio.accept(100_000L))
    }
}

    @Test fun convertsPcmFramePositionToMicroseconds() {
        assertEquals(0L, pcmFramePositionToUs(0L, 48_000))
        assertEquals(1_000_000L, pcmFramePositionToUs(48_000L, 48_000))
        assertEquals(500_000L, pcmFramePositionToUs(24_000L, 48_000))
    }

    @Test fun rejectsNegativeFramePosition() {
        assertTrue(runCatching { pcmFramePositionToUs(-1L, 48_000) }.isFailure)
    }

    @Test fun rejectsTimestampMultiplicationOverflow() {
        assertTrue(runCatching { pcmFramePositionToUs(Long.MAX_VALUE, 48_000) }.isFailure)
    }

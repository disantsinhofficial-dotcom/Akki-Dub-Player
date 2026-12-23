package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AacEncodingConfigTest {
    @Test fun acceptsSupportedMonoAndStereoFormats() {
        assertEquals(128_000, AacEncodingConfig(48_000, 2).bitRate)
        assertEquals(48_000, AacEncodingConfig(48_000, 1, 96_000).sampleRateHz)
    }

    @Test fun rejectsUnsupportedSampleRateChannelCountAndBitrate() {
        assertTrue(runCatching { AacEncodingConfig(7_999, 2) }.isFailure)
        assertTrue(runCatching { AacEncodingConfig(48_000, 6) }.isFailure)
        assertTrue(runCatching { AacEncodingConfig(48_000, 2, 20_000) }.isFailure)
        assertTrue(runCatching { AacEncodingConfig(96_001, 1) }.isFailure)
    }
}

package com.akki.dubplayer

import org.junit.Assert.assertTrue
import org.junit.Test

class MovieAudioPcmDecoderTest {
    @Test fun rejectsNonPositiveDecodedMemoryLimit() {
        assertTrue(runCatching { MovieAudioPcmDecoder(0) }.isFailure)
        assertTrue(runCatching { MovieAudioPcmDecoder(-1) }.isFailure)
    }

    @Test fun acceptsSmallPositiveDecodedMemoryLimit() {
        assertTrue(runCatching { MovieAudioPcmDecoder(1) }.isSuccess)
    }
}

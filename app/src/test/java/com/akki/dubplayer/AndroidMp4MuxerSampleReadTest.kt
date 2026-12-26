package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class AndroidMp4MuxerSampleReadTest {
    @Test fun acceptsExactSampleRead() {
        assertEquals(1024, validateExtractorSampleRead(1024L, 1024, "video"))
    }

    @Test fun rejectsTruncatedSampleRead() {
        assertThrows(IOException::class.java) {
            validateExtractorSampleRead(1024L, 1000, "video")
        }
    }

    @Test fun rejectsEmptySampleForPositiveExpectedSize() {
        assertThrows(IOException::class.java) {
            validateExtractorSampleRead(1024L, 0, "Hindi audio")
        }
    }

    @Test fun rejectsEndOfStreamWhenSampleWasExpected() {
        assertThrows(IOException::class.java) {
            validateExtractorSampleRead(1024L, -1, "video")
        }
    }

    @Test fun rejectsNonPositiveExpectedSize() {
        assertThrows(IOException::class.java) {
            validateExtractorSampleRead(0L, 0, "Hindi audio")
        }
    }
}

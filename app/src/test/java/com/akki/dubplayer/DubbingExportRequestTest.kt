package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DubbingExportRequestTest {
    @Test fun acceptsThreeDistinctUris() {
        val request = DubbingExportRequest(
            "content://source/movie",
            "content://cache/temp-audio",
            "content://output/final-movie"
        )
        assertEquals("content://output/final-movie", request.outputMp4Uri)
    }

    @Test fun rejectsBlankOrReusedUris() {
        assertTrue(runCatching {
            DubbingExportRequest("", "content://temp/audio", "content://output/movie")
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportRequest(
                "content://source/movie",
                "content://source/movie",
                "content://output/movie"
            )
        }.isFailure)
        assertTrue(runCatching {
            DubbingExportRequest(
                "content://source/movie",
                "content://temp/audio",
                "content://temp/audio"
            )
        }.isFailure)
    }
}

package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhisperTranscriptMapperTest {
    @Test fun mapsTokenTimestampsToBoundedChunkLocalDialogue() {
        val dialogue = WhisperTranscriptMapper.toDialogue(
            WhisperOfflineRecognition("Hello there.", listOf("Hello", " there."), listOf(0.25f, 1.1f)),
            5_000L
        )
        assertEquals(250L, dialogue?.startMs)
        assertEquals(1_600L, dialogue?.endMs)
        assertEquals("Hello there.", dialogue?.text)
    }

    @Test fun clampsFinalTimestampToChunkBoundary() {
        val dialogue = WhisperTranscriptMapper.toDialogue(
            WhisperOfflineRecognition("Finished.", listOf("Finished."), listOf(2.9f)),
            3_000L
        )
        assertEquals(2_900L, dialogue?.startMs)
        assertEquals(3_000L, dialogue?.endMs)
    }

    @Test fun fallsBackToWholeChunkWhenTimestampsAreUnavailable() {
        val dialogue = WhisperTranscriptMapper.toDialogue(
            WhisperOfflineRecognition("No timestamp.", listOf("No timestamp."), listOf(Float.NaN)),
            4_000L
        )
        assertEquals(0L, dialogue?.startMs)
        assertEquals(4_000L, dialogue?.endMs)
    }

    @Test fun ignoresEmptyRecognitionText() {
        assertNull(WhisperTranscriptMapper.toDialogue(
            WhisperOfflineRecognition("  ", emptyList(), emptyList()), 1_000L
        ))
    }
}

package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class DubbingExportArtifactCleanupTest {
    @Test
    fun successfulExportDeletesOnlyTemporaryAudio() {
        val deleted = mutableListOf<String>()

        cleanupDubbingExportArtifacts(
            intermediateAudio = "temporary-aac",
            outputVideo = "final-mp4",
            exportCompleted = true,
            delete = deleted::add
        )

        assertEquals(listOf("temporary-aac"), deleted)
    }

    @Test
    fun failedExportDeletesTemporaryAudioAndPartialVideo() {
        val deleted = mutableListOf<String>()

        cleanupDubbingExportArtifacts(
            intermediateAudio = "temporary-aac",
            outputVideo = "partial-mp4",
            exportCompleted = false,
            delete = deleted::add
        )

        assertEquals(listOf("temporary-aac", "partial-mp4"), deleted)
    }

    @Test
    fun failedAudioCleanupDoesNotPreventPartialVideoCleanup() {
        val attempted = mutableListOf<String>()

        cleanupDubbingExportArtifacts(
            intermediateAudio = "temporary-aac",
            outputVideo = "partial-mp4",
            exportCompleted = false
        ) { uri ->
            attempted += uri
            if (uri == "temporary-aac") error("simulated delete failure")
        }

        assertEquals(listOf("temporary-aac", "partial-mp4"), attempted)
    }
}

package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DubbingRenderManifestTest {
    private val voice = HindiVoiceProfile("hi-1", "provider", "hi-IN")

    private fun project() = DubbingProject(
        id = "project-1",
        sourceVideoUri = "content://movie",
        speakers = listOf(DubbingSpeaker("speaker-1", "Narrator", voiceId = voice.id))
    )

    private fun request(id: String, start: Long, end: Long, speaker: String = "speaker-1") =
        VoiceGenerationRequest(id, start, end, "नमस्ते", speaker, voice)

    private fun audio(id: String, duration: Long) =
        SpeechSynthesisResponse(id, "file://$id", duration)

    @Test fun buildsClipsInTimelineOrderAndPreservesSourceReferences() {
        val manifest = DubbingRenderManifestBuilder.build(
            project(),
            requests = listOf(request("b", 2000, 3000), request("a", 0, 1500)),
            generated = listOf(audio("b", 800), audio("a", 1000))
        )
        assertEquals("project-1", manifest.projectId)
        assertEquals("content://movie", manifest.sourceVideoUri)
        assertEquals(listOf("a", "b"), manifest.clips.map { it.dialogueId })
        assertEquals("file://a", manifest.clips.first().audioUri)
        assertEquals("speaker-1", manifest.clips.first().speakerId)
    }

    @Test fun calculatesTimelineEndFromRecommendedPlaybackSpeed() {
        val manifest = DubbingRenderManifestBuilder.build(
            project(),
            requests = listOf(request("a", 0, 1000)),
            generated = listOf(audio("a", 1100))
        )
        val clip = manifest.clips.single()
        assertEquals(1.1f, clip.playbackSpeed, 0.001f)
        assertEquals(1000L, clip.timelineEndMs)
        assertEquals(1100L, clip.sourceDurationMs)
    }

    @Test fun usesAdjustedClipDurationForDuckingWindows() {
        val manifest = DubbingRenderManifestBuilder.build(
            project(),
            requests = listOf(request("a", 0, 1000), request("b", 1200, 2200)),
            generated = listOf(audio("a", 1100), audio("b", 900)),
            settings = DubbingMixSettings(
                originalAudioMode = OriginalAudioMixMode.DUCK,
                duckedOriginalAudioGain = 0.15f
            )
        )
        // The first rendered clip ends at 1000ms and the second starts at 1200ms;
        // the 200ms gap must remain unducked.
        assertEquals(2, manifest.originalAudioDuckingWindows.size)
        assertEquals(0L, manifest.originalAudioDuckingWindows[0].startMs)
        assertEquals(1000L, manifest.originalAudioDuckingWindows[0].endMs)
        assertEquals(1200L, manifest.originalAudioDuckingWindows[1].startMs)
        assertEquals(2100L, manifest.originalAudioDuckingWindows[1].endMs)
    }

    @Test fun rejectsDialogueWithUnknownSpeaker() {
        try {
            DubbingRenderManifestBuilder.build(
                project(),
                requests = listOf(request("a", 0, 1000, "missing")),
                generated = listOf(audio("a", 500))
            )
            fail("Expected unknown speaker to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsMissingGeneratedAudio() {
        try {
            DubbingRenderManifestBuilder.build(
                project(),
                requests = listOf(request("a", 0, 1000)),
                generated = emptyList()
            )
            fail("Expected missing audio to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsDialogueThatCannotFitWithinSpeedLimit() {
        try {
            DubbingRenderManifestBuilder.build(
                project(),
                requests = listOf(request("a", 0, 1000)),
                generated = listOf(audio("a", 1500)),
                maxSpeechSpeed = 1.25f
            )
            fail("Expected excessive speed requirement to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun emptyOriginalAudioDuckingWindowsWhenOriginalAudioIsMuted() {
        val manifest = DubbingRenderManifestBuilder.build(
            project(),
            requests = listOf(request("a", 0, 1000)),
            generated = listOf(audio("a", 500)),
            settings = DubbingMixSettings(originalAudioMode = OriginalAudioMixMode.MUTE)
        )
        assertEquals(0f, manifest.originalAudioBaseGain)
        assertTrue(manifest.originalAudioDuckingWindows.isEmpty())
    }
}

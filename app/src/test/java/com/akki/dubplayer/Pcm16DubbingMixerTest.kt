package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class Pcm16DubbingMixerTest {
    private fun manifest(
        clips: List<DubbingRenderClip>,
        baseGain: Float = 1f,
        ducking: List<OriginalAudioDuckingWindow> = emptyList()
    ) = DubbingRenderManifest("p", "content://movie", clips, baseGain, ducking)

    private fun dialogue(id: String, samples: ShortArray, channels: Int = 1, rate: Int = 1000) =
        DecodedDialoguePcm(id, samples, rate, channels)

    private fun clip(
        id: String,
        start: Long = 0,
        end: Long = 4,
        speed: Float = 1f,
        gain: Float = 1f
    ) = DubbingRenderClip(id, "speaker", "file://$id", start, 4, speed, end, gain)

    @Test fun mixesDialogueWithOriginalPcm() {
        val result = Pcm16DubbingMixer.mix(
            shortArrayOf(1000, 1000, 1000, 1000), 1000, 1,
            manifest(listOf(clip("a"))),
            listOf(dialogue("a", shortArrayOf(500, 500, 500, 500)))
        )
        assertEquals(listOf(1500, 1500, 1500, 1500), result.samples.map { it.toInt() })
    }

    @Test fun appliesDuckingOnlyInsideConfiguredWindow() {
        val result = Pcm16DubbingMixer.mix(
            shortArrayOf(1000, 1000, 1000, 1000), 1000, 1,
            manifest(
                listOf(clip("a", gain = 0f)),
                baseGain = 1f,
                ducking = listOf(OriginalAudioDuckingWindow(1, 3, 0.2f))
            ),
            listOf(dialogue("a", shortArrayOf(0, 0, 0, 0)))
        )
        assertEquals(listOf(1000, 200, 200, 1000), result.samples.map { it.toInt() })
    }

    @Test fun extendsOutputForDialogueBeyondOriginalAudioDuration() {
        val result = Pcm16DubbingMixer.mix(
            shortArrayOf(1000, 1000), 1000, 1,
            manifest(listOf(clip("a", start = 2, end = 6))),
            listOf(dialogue("a", shortArrayOf(500, 500, 500, 500)))
        )
        assertEquals(listOf(1000, 1000, 500, 500, 500, 500), result.samples.map { it.toInt() })
    }

    @Test fun appliesPlaybackSpeedByResamplingDialogueFrames() {
        val result = Pcm16DubbingMixer.mix(
            shortArrayOf(0, 0), 1000, 1,
            manifest(listOf(clip("a", start = 0, end = 2, speed = 2f))),
            listOf(dialogue("a", shortArrayOf(100, 200, 300, 400)))
        )
        assertEquals(listOf(100, 300), result.samples.map { it.toInt() })
    }

    @Test fun clampsSummedSamplesToPcm16Range() {
        val result = Pcm16DubbingMixer.mix(
            shortArrayOf(30000), 1000, 1,
            manifest(listOf(clip("a", end = 1))),
            listOf(dialogue("a", shortArrayOf(10000)))
        )
        assertEquals(Short.MAX_VALUE.toInt(), result.samples.single().toInt())
    }

    @Test fun supportsStereoInterleavedSamples() {
        val result = Pcm16DubbingMixer.mix(
            shortArrayOf(100, 200, 100, 200), 1000, 2,
            manifest(listOf(clip("a"))),
            listOf(dialogue("a", shortArrayOf(10, 20, 10, 20), channels = 2))
        )
        assertEquals(listOf(110, 220, 110, 220), result.samples.map { it.toInt() })
        assertEquals(2, result.channelCount)
    }

    @Test fun rejectsDialogueWithDifferentSampleRate() {
        try {
            Pcm16DubbingMixer.mix(
                shortArrayOf(0), 1000, 1,
                manifest(listOf(clip("a", end = 1))),
                listOf(dialogue("a", shortArrayOf(1), rate = 48000))
            )
            throw AssertionError("Expected mismatched sample rate to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsDialogueWithDifferentChannelCount() {
        try {
            Pcm16DubbingMixer.mix(
                shortArrayOf(0), 1000, 1,
                manifest(listOf(clip("a", end = 1))),
                listOf(dialogue("a", shortArrayOf(1, 2), channels = 2))
            )
            throw AssertionError("Expected mismatched channel count to be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsInvalidDialoguePcmAtConstruction() {
        val invalidRate = runCatching {
            DecodedDialoguePcm("a", shortArrayOf(1), 0, 1)
        }
        val invalidChannels = runCatching {
            DecodedDialoguePcm("a", shortArrayOf(1, 2, 3), 1000, 2)
        }
        val emptySamples = runCatching {
            DecodedDialoguePcm("a", shortArrayOf(), 1000, 1)
        }
        assertEquals(true, invalidRate.isFailure)
        assertEquals(true, invalidChannels.isFailure)
        assertEquals(true, emptySamples.isFailure)
    }

    @Test fun rejectsMixWhenOutputWouldExceedMemoryBudget() {
        val failure = runCatching {
            Pcm16DubbingMixer.mix(
                shortArrayOf(1000, 1000, 1000, 1000), 1000, 1,
                manifest(emptyList()),
                emptyList(),
                maxOutputBytes = 4L
            )
        }
        assertEquals(true, failure.isFailure)
    }

    @Test fun rejectsNonPositiveOutputMemoryBudget() {
        val failure = runCatching {
            Pcm16DubbingMixer.mix(
                shortArrayOf(1000), 1000, 1,
                manifest(emptyList()),
                emptyList(),
                maxOutputBytes = 0L
            )
        }
        assertEquals(true, failure.isFailure)
    }

    @Test fun rejectsMissingDecodedDialogue() {
        try {
            Pcm16DubbingMixer.mix(
                shortArrayOf(0), 1000, 1,
                manifest(listOf(clip("a", end = 1))),
                emptyList()
            )
            throw AssertionError("Expected missing decoded dialogue to be rejected")
        } catch (_: IllegalArgumentException) { }
    }
}

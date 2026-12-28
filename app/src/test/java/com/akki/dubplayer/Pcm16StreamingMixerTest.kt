package com.akki.dubplayer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.io.path.createTempDirectory

class Pcm16StreamingMixerTest {
    private fun manifest(
        clips: List<DubbingRenderClip>,
        baseGain: Float = 1f,
        ducking: List<OriginalAudioDuckingWindow> = emptyList()
    ) = DubbingRenderManifest("p", "content://movie", clips, baseGain, ducking)

    private fun clip(id: String, start: Long = 0, end: Long = 4, speed: Float = 1f, gain: Float = 1f) =
        DubbingRenderClip(id, "speaker", "file://$id", start, 4, speed, end, gain)

    @Test fun exportFrameCountRespectsDeclaredTimelineEndWhenDecodedAudioIsLonger() {
        val declaredClip = clip("a", start = 1, end = 3)
        assertEquals(3L, timelineBoundedDialogueEndFrame(
            sourceFrames = 10L,
            clip = declaredClip,
            sampleRateHz = 1000
        ))
    }

    @Test fun exportFrameCountUsesDecodedDurationWhenItEndsBeforeTimelineLimit() {
        val declaredClip = clip("a", start = 1, end = 10)
        assertEquals(3L, timelineBoundedDialogueEndFrame(
            sourceFrames = 2L,
            clip = declaredClip,
            sampleRateHz = 1000
        ))
    }

    @Test fun chunkedOutputMatchesExistingMixerAcrossChunkBoundaries() = runBlocking {
        val source = shortArrayOf(1000, 1000, 1000, 1000, 1000, 1000)
        val clips = listOf(clip("a", start = 1, end = 3, speed = 2f))
        val manifest = manifest(clips, baseGain = 0.8f,
            ducking = listOf(OriginalAudioDuckingWindow(2, 4, 0.25f)))
        val dialogue = listOf(DecodedDialoguePcm("a", shortArrayOf(500, 1000, 1500, 2000), 1000, 1))
        val expected = Pcm16DubbingMixer.mix(source, 1000, 1, manifest, dialogue)
        val chunks = mutableListOf<Pcm16AudioChunk>()

        val frames = Pcm16StreamingMixer.mixToChunks(
            originalFrameCount = source.size.toLong(),
            sampleRateHz = 1000,
            channelCount = 1,
            manifest = manifest,
            dialogueAudio = dialogue,
            chunkFrames = 2,
            readOriginal = { start, count ->
                source.copyOfRange(start.toInt(), start.toInt() + count)
            },
            emit = { chunks += it }
        )

        assertEquals(expected.samples.toList(), chunks.flatMap { it.samples.toList() })
        assertEquals(expected.samples.size.toLong(), frames)
        assertEquals(listOf(2, 2, 2), chunks.map { it.frameCount })
        assertEquals(listOf(0L, 2L, 4L), chunks.map { it.startFrame })
    }

    @Test fun emitsSilenceAfterSourceEndsWhenDialogueExtendsTimeline() = runBlocking {
        val dialogue = listOf(DecodedDialoguePcm("a", shortArrayOf(7, 8, 9), 1000, 1))
        val chunks = mutableListOf<Pcm16AudioChunk>()
        val frames = Pcm16StreamingMixer.mixToChunks(
            originalFrameCount = 1,
            sampleRateHz = 1000,
            channelCount = 1,
            manifest = manifest(listOf(clip("a", start = 1, end = 4))),
            dialogueAudio = dialogue,
            chunkFrames = 2,
            readOriginal = { _, count -> ShortArray(count) { 100 } },
            emit = { chunks += it }
        )
        assertEquals(4L, frames)
        assertEquals(listOf(100, 7, 8, 9), chunks.flatMap { it.samples.toList() }.map { it.toInt() })
    }

    @Test fun rejectsSourceReaderReturningWrongChunkLength() = runBlocking {
        val failure = runCatching {
            Pcm16StreamingMixer.mixToChunks(
                originalFrameCount = 2,
                sampleRateHz = 1000,
                channelCount = 1,
                manifest = manifest(emptyList()),
                dialogueAudio = emptyList(),
                chunkFrames = 2,
                readOriginal = { _, _ -> shortArrayOf(1) },
                emit = {}
            )
        }
        assertEquals(true, failure.isFailure)
    }

    @Test fun rejectsUnsafeChunkSize() = runBlocking {
        val failure = runCatching {
            Pcm16StreamingMixer.mixToChunks(
                originalFrameCount = 0,
                sampleRateHz = 8000,
                channelCount = 1,
                manifest = manifest(emptyList()),
                dialogueAudio = emptyList(),
                chunkFrames = Pcm16StreamingMixer.MAX_CHUNK_FRAMES + 1,
                readOriginal = { _, _ -> shortArrayOf() },
                emit = {}
            )
        }
        assertEquals(true, failure.isFailure)
    }
    @Test fun fileBackedChunkMixMatchesDecodedArrayMixer() = runBlocking {
        val directory = createTempDirectory().toFile()
        val originalStore = Pcm16FileStore.create(directory, 1000, 1)
        val dialogueStore = Pcm16FileStore.create(directory, 1000, 1)
        try {
            val source = shortArrayOf(1000, 1000, 1000, 1000, 1000, 1000)
            val dialogueSamples = shortArrayOf(500, 1000, 1500, 2000)
            originalStore.append(source.copyOfRange(0, 3))
            originalStore.append(source.copyOfRange(3, 6))
            dialogueStore.append(dialogueSamples.copyOfRange(0, 2))
            dialogueStore.append(dialogueSamples.copyOfRange(2, 4))
            val renderManifest = manifest(
                listOf(clip("a", start = 1, end = 3, speed = 2f)),
                baseGain = 0.8f,
                ducking = listOf(OriginalAudioDuckingWindow(2, 4, 0.25f))
            )
            val expected = Pcm16DubbingMixer.mix(
                source, 1000, 1, renderManifest,
                listOf(DecodedDialoguePcm("a", dialogueSamples, 1000, 1))
            )
            val chunks = mutableListOf<Pcm16AudioChunk>()
            val frames = Pcm16StreamingMixer.mixFileStoresToChunks(
                original = originalStore,
                manifest = renderManifest,
                dialogueStores = mapOf("a" to dialogueStore),
                chunkFrames = 2,
                emit = { chunks += it }
            )
            assertEquals(expected.samples.toList(), chunks.flatMap { it.samples.toList() })
            assertEquals(expected.samples.size.toLong(), frames)
            assertEquals(listOf(2, 2, 2), chunks.map { it.frameCount })
        } finally {
            originalStore.delete()
            dialogueStore.delete()
            directory.deleteRecursively()
        }
    }

    @Test fun fileBackedMixerAddsSilenceAfterSourceEnds() = runBlocking {
        val directory = createTempDirectory().toFile()
        val originalStore = Pcm16FileStore.create(directory, 1000, 1)
        val dialogueStore = Pcm16FileStore.create(directory, 1000, 1)
        try {
            originalStore.append(shortArrayOf(100))
            dialogueStore.append(shortArrayOf(7, 8, 9))
            val chunks = mutableListOf<Pcm16AudioChunk>()
            val frames = Pcm16StreamingMixer.mixFileStoresToChunks(
                original = originalStore,
                manifest = manifest(listOf(clip("a", start = 1, end = 4))),
                dialogueStores = mapOf("a" to dialogueStore),
                chunkFrames = 2,
                emit = { chunks += it }
            )
            assertEquals(4L, frames)
            assertEquals(listOf(100, 7, 8, 9), chunks.flatMap { it.samples.toList() }.map { it.toInt() })
        } finally {
            originalStore.delete()
            dialogueStore.delete()
            directory.deleteRecursively()
        }
    }


    @Test fun clipsDialogueAtDeclaredTimelineEndEvenWhenDecodedAudioIsLonger() = runBlocking {
        val source = ShortArray(5)
        val dialogue = listOf(DecodedDialoguePcm("a", shortArrayOf(10, 20, 30, 40), 1000, 1))
        val chunks = mutableListOf<Pcm16AudioChunk>()
        val frames = Pcm16StreamingMixer.mixToChunks(
            originalFrameCount = source.size.toLong(),
            sampleRateHz = 1000,
            channelCount = 1,
            manifest = manifest(listOf(clip("a", start = 1, end = 3))),
            dialogueAudio = dialogue,
            chunkFrames = 2,
            readOriginal = { start, count -> source.copyOfRange(start.toInt(), start.toInt() + count) },
            emit = { chunks += it }
        )
        assertEquals(5L, frames)
        assertEquals(listOf(0, 10, 20, 0, 0), chunks.flatMap { it.samples.toList() }.map { it.toInt() })
    }

    @Test fun fileBackedMixerClipsDialogueAtDeclaredTimelineEnd() = runBlocking {
        val directory = createTempDirectory().toFile()
        val originalStore = Pcm16FileStore.create(directory, 1000, 1)
        val dialogueStore = Pcm16FileStore.create(directory, 1000, 1)
        try {
            originalStore.append(ShortArray(5))
            dialogueStore.append(shortArrayOf(10, 20, 30, 40))
            val chunks = mutableListOf<Pcm16AudioChunk>()
            val frames = Pcm16StreamingMixer.mixFileStoresToChunks(
                original = originalStore,
                manifest = manifest(listOf(clip("a", start = 1, end = 3))),
                dialogueStores = mapOf("a" to dialogueStore),
                chunkFrames = 2,
                emit = { chunks += it }
            )
            assertEquals(5L, frames)
            assertEquals(listOf(0, 10, 20, 0, 0), chunks.flatMap { it.samples.toList() }.map { it.toInt() })
        } finally {
            originalStore.delete()
            dialogueStore.delete()
            directory.deleteRecursively()
        }
    }

}

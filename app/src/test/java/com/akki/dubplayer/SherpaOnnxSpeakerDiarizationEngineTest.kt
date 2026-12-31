package com.akki.dubplayer

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

class SherpaOnnxSpeakerDiarizationEngineTest {

    private class FakeRuntime : SpeakerEmbeddingRuntime {
        private val registered = mutableListOf<Pair<Float, String>>()
        var closed = false
        var computedEmbeddings = 0

        override fun computeEmbedding(samples: FloatArray, sampleRateHz: Int): FloatArray {
            assertEquals(16_000, sampleRateHz)
            computedEmbeddings++
            return floatArrayOf(samples.average().toFloat())
        }

        override fun matchOrRegister(embedding: FloatArray): String {
            val value = embedding.single()
            return registered.firstOrNull { abs(it.first - value) < 0.1f }?.second
                ?: "speaker-${registered.size + 1}".also { registered += value to it }
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun matchesRepeatedVoiceAcrossTurnsAndDeletesTemporaryPcm(): Unit = runBlocking {
        val directory = Files.createTempDirectory("akki-speaker-test").toFile()
        val sourceAudio = File(directory, "movie.m4a").apply { writeBytes(byteArrayOf(1)) }
        val model = File(directory, "speaker.onnx").apply { writeBytes(byteArrayOf(1)) }
        val pcm = Pcm16FileStore.create(directory, 16_000, 1)
        val samples = ShortArray(48_000) { index ->
            when (index / 16_000) {
                0, 2 -> 10_000
                else -> -10_000
            }.toShort()
        }
        pcm.append(samples)
        val runtime = FakeRuntime()

        val engine = SherpaOnnxSpeakerDiarizationEngine(
            context = mock(Context::class.java),
            modelFile = model,
            decodeAudio = SpeakerDiarizationAudioDecoder { pcm },
            runtimeFactory = SpeakerEmbeddingRuntimeFactory { runtime }
        )

        val result = engine.identify(
            SpeakerDiarizationRequest(
                dialogue = listOf(
                    SpeakerDiarizationInput("line-a", 0, 1_000, "First"),
                    SpeakerDiarizationInput("line-b", 1_000, 2_000, "Second"),
                    SpeakerDiarizationInput("line-c", 2_000, 3_000, "Again")
                ),
                audioFile = sourceAudio
            )
        )

        assertEquals(
            listOf("speaker-1", "speaker-2", "speaker-1"),
            result.assignments.map { it.speakerId }
        )
        assertEquals(3, runtime.computedEmbeddings)
        assertTrue(runtime.closed)
        assertFalse(pcm.file.exists())
        directory.deleteRecursively()
    }


    @Test
    fun multipleShortTurnsRemainSeparateAndExplicitlyUnverified(): Unit = runBlocking {
        val directory = Files.createTempDirectory("akki-speaker-short-multiple").toFile()
        val sourceAudio = File(directory, "movie.m4a").apply { writeBytes(byteArrayOf(1)) }
        val model = File(directory, "speaker.onnx").apply { writeBytes(byteArrayOf(1)) }
        val pcm = Pcm16FileStore.create(directory, 16_000, 1).also {
            it.append(ShortArray(32_000) { 5_000 })
        }
        val runtime = FakeRuntime()
        val engine = SherpaOnnxSpeakerDiarizationEngine(
            context = mock(Context::class.java),
            modelFile = model,
            decodeAudio = SpeakerDiarizationAudioDecoder { pcm },
            runtimeFactory = SpeakerEmbeddingRuntimeFactory { runtime }
        )

        val result = engine.identify(
            SpeakerDiarizationRequest(
                dialogue = listOf(
                    SpeakerDiarizationInput("short-a", 100, 600, "Yes"),
                    SpeakerDiarizationInput("short-b", 700, 1_200, "No")
                ),
                audioFile = sourceAudio
            )
        )

        assertEquals(
            listOf("speaker-unverified-short-a", "speaker-unverified-short-b"),
            result.assignments.map { it.speakerId }
        )
        assertEquals(listOf(0f, 0f), result.assignments.map { it.confidence })
        assertEquals(0, runtime.computedEmbeddings)
        assertTrue(runtime.closed)
        assertFalse(pcm.file.exists())
        directory.deleteRecursively()
    }

    @Test
    fun shortDialogueIsMarkedUnverifiedInsteadOfGuessing(): Unit = runBlocking {
        val directory = Files.createTempDirectory("akki-speaker-short-test").toFile()
        val sourceAudio = File(directory, "movie.m4a").apply { writeBytes(byteArrayOf(1)) }
        val model = File(directory, "speaker.onnx").apply { writeBytes(byteArrayOf(1)) }
        val pcm = Pcm16FileStore.create(directory, 16_000, 1).also {
            it.append(ShortArray(32_000) { 5_000 })
        }
        val runtime = FakeRuntime()
        val engine = SherpaOnnxSpeakerDiarizationEngine(
            context = mock(Context::class.java),
            modelFile = model,
            decodeAudio = SpeakerDiarizationAudioDecoder { pcm },
            runtimeFactory = SpeakerEmbeddingRuntimeFactory { runtime }
        )

        val result = engine.identify(
            SpeakerDiarizationRequest(
                dialogue = listOf(SpeakerDiarizationInput("short", 100, 600, "Yes")),
                audioFile = sourceAudio
            )
        )

        assertEquals("speaker-unverified-short", result.assignments.single().speakerId)
        assertEquals(0, runtime.computedEmbeddings)
        assertTrue(runtime.closed)
        assertFalse(pcm.file.exists())
        directory.deleteRecursively()
    }
}

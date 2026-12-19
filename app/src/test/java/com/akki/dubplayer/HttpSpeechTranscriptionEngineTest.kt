package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpSpeechTranscriptionEngineTest {

    @Test
    fun createsCloudEngineForHttpsEndpoint() {
        val engine = HttpSpeechTranscriptionEngine(
            endpoint = "https://speech.example.test/v1/transcribe",
            bearerToken = "test-token"
        )

        assertEquals("cloud-http", engine.engineId)
        assertEquals(DubbingMode.CLOUD, engine.mode)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonHttpsEndpoint() {
        HttpSpeechTranscriptionEngine(
            endpoint = "http://speech.example.test/transcribe",
            bearerToken = "test-token"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankBearerToken() {
        HttpSpeechTranscriptionEngine(
            endpoint = "https://speech.example.test/transcribe",
            bearerToken = " "
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveTimeout() {
        HttpSpeechTranscriptionEngine(
            endpoint = "https://speech.example.test/transcribe",
            bearerToken = "test-token",
            connectTimeoutMs = 0
        )
    }

    @Test
    fun engineIdentifierCanBeConfigured() {
        val engine = HttpSpeechTranscriptionEngine(
            endpoint = "https://speech.example.test/transcribe",
            bearerToken = "test-token",
            engineId = "my-private-speech-service"
        )

        assertTrue(engine.engineId.startsWith("my-private"))
    }
}

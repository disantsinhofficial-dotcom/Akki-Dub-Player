package com.akki.dubplayer

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RetryingSpeechTranscriptionEngineTest {

    private val request = SpeechTranscriptionRequest(
        audioFilePath = "/tmp/audio.m4a",
        chunkStartMs = 0L,
        chunkEndMs = 5_000L
    )

    @Test
    fun retriesTransientNetworkFailureThenReturnsResponse() = runBlocking {
        var calls = 0
        val delegate = FakeEngine {
            calls++
            if (calls < 3) throw IOException("temporary network failure")
            SpeechTranscriptionResponse("en-US", emptyList())
        }

        val engine = RetryingSpeechTranscriptionEngine(
            delegate = delegate,
            maxAttempts = 3,
            initialBackoffMs = 0L,
            maxBackoffMs = 0L
        )
        val response = engine.transcribe(request)

        assertEquals(3, calls)
        assertEquals("en-US", response.detectedLanguageTag)
    }

    @Test
    fun doesNotRetryNonRetryableHttpClientError() = runBlocking {
        var calls = 0
        val delegate = FakeEngine {
            calls++
            throw SpeechTranscriptionHttpException(401, "unauthorized")
        }
        val engine = RetryingSpeechTranscriptionEngine(
            delegate, maxAttempts = 4, initialBackoffMs = 0L, maxBackoffMs = 0L
        )

        try {
            engine.transcribe(request)
            throw AssertionError("Expected HTTP exception")
        } catch (error: SpeechTranscriptionHttpException) {
            assertEquals(401, error.statusCode)
        }
        assertEquals(1, calls)
    }

    @Test
    fun retriesRateLimitResponseWithinAttemptLimit() = runBlocking {
        var calls = 0
        val delegate = FakeEngine {
            calls++
            if (calls == 1) throw SpeechTranscriptionHttpException(429, "rate limited")
            SpeechTranscriptionResponse("en-US", emptyList())
        }
        val engine = RetryingSpeechTranscriptionEngine(
            delegate, maxAttempts = 2, initialBackoffMs = 0L, maxBackoffMs = 0L
        )

        engine.transcribe(request)
        assertEquals(2, calls)
    }

    @Test
    fun stopsAfterConfiguredMaximumAttempts() = runBlocking {
        var calls = 0
        val delegate = FakeEngine {
            calls++
            throw IOException("offline")
        }
        val engine = RetryingSpeechTranscriptionEngine(
            delegate, maxAttempts = 2, initialBackoffMs = 0L, maxBackoffMs = 0L
        )

        try {
            engine.transcribe(request)
            throw AssertionError("Expected IOException")
        } catch (_: IOException) {
            // Expected after exactly two attempts.
        }
        assertEquals(2, calls)
    }

    private class FakeEngine(
        private val action: suspend () -> SpeechTranscriptionResponse
    ) : SpeechTranscriptionEngine {
        override val engineId: String = "fake"
        override val mode: DubbingMode = DubbingMode.CLOUD
        override suspend fun transcribe(
            request: SpeechTranscriptionRequest
        ): SpeechTranscriptionResponse = action()
    }
}

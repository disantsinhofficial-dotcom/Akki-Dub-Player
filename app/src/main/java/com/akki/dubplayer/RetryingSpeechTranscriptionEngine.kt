package com.akki.dubplayer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import java.io.IOException

/**
 * Adds bounded retry behavior around an existing speech provider.
 * Retries transient network failures, HTTP 408/429 and server-side 5xx only.
 * Authentication and other client errors are returned immediately.
 */
class RetryingSpeechTranscriptionEngine(
    private val delegate: SpeechTranscriptionEngine,
    private val maxAttempts: Int = 3,
    private val initialBackoffMs: Long = 1_000L,
    private val maxBackoffMs: Long = 8_000L
) : SpeechTranscriptionEngine {

    init {
        require(maxAttempts >= 1) { "At least one attempt is required" }
        require(initialBackoffMs >= 0L) { "Initial backoff cannot be negative" }
        require(maxBackoffMs >= initialBackoffMs) { "Maximum backoff must be at least initial backoff" }
    }

    override val engineId: String = "${delegate.engineId}-retry"
    override val mode: DubbingMode = delegate.mode

    override suspend fun transcribe(
        request: SpeechTranscriptionRequest
    ): SpeechTranscriptionResponse {
        var attempt = 1
        var backoff = initialBackoffMs
        while (true) {
            coroutineContext.ensureActive()
            try {
                return delegate.transcribe(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                if (attempt >= maxAttempts || !error.isRetryable()) throw error
                delay(backoff)
                backoff = (backoff * 2L).coerceAtMost(maxBackoffMs)
                attempt++
            }
        }
    }

    private fun IOException.isRetryable(): Boolean =
        this !is SpeechTranscriptionHttpException ||
            statusCode == 408 ||
            statusCode == 429 ||
            statusCode in 500..599
}

package com.akki.dubplayer

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HttpDialogueTranslationEngineTest {

    @Test
    fun createsCloudTranslationEngineForHttpsEndpoint() {
        val engine = HttpDialogueTranslationEngine(
            endpoint = "https://translate.example.test/v1/translate",
            bearerTokenProvider = { "test-id-token" },
            appCheckTokenProvider = { "test-app-check-token" }
        )

        assertEquals("cloud-translation-http", engine.engineId)
        assertEquals(DubbingMode.CLOUD, engine.mode)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonHttpsEndpoint() {
        HttpDialogueTranslationEngine(
            endpoint = "http://translate.example.test/translate",
            bearerTokenProvider = { "test-id-token" },
            appCheckTokenProvider = { "test-app-check-token" }
        )
    }

    @Test
    fun rejectsMissingRuntimeAuthTokens() {
        assertThrows(IOException::class.java) {
            validateTranslationAuthTokens("", "test-app-check-token")
        }
        assertThrows(IOException::class.java) {
            validateTranslationAuthTokens("test-id-token", " ")
        }
    }

    @Test
    fun acceptsOnlyExactRequestedDialogueIdCoverage() {
        validateTranslationResponseIds(
            mapOf("segment-0" to "नमस्ते", "segment-1" to "चलो।"),
            listOf("segment-0", "segment-1")
        )
    }

    @Test
    fun rejectsMissingOrUnexpectedDialogueIds() {
        assertThrows(IOException::class.java) {
            validateTranslationResponseIds(
                mapOf("segment-0" to "नमस्ते"),
                listOf("segment-0", "segment-1")
            )
        }
        assertThrows(IOException::class.java) {
            validateTranslationResponseIds(
                mapOf("segment-0" to "नमस्ते", "extra" to "अतिरिक्त"),
                listOf("segment-0")
            )
        }
    }

    @Test
    fun rejectsDuplicateRequestedDialogueIds() {
        assertThrows(IOException::class.java) {
            validateTranslationResponseIds(
                mapOf("segment-0" to "नमस्ते"),
                listOf("segment-0", "segment-0")
            )
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveTimeout() {
        HttpDialogueTranslationEngine(
            endpoint = "https://translate.example.test/translate",
            bearerTokenProvider = { "test-id-token" },
            appCheckTokenProvider = { "test-app-check-token" },
            readTimeoutMs = 0
        )
    }
}

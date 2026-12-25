package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class HttpDialogueTranslationEngineTest {

    @Test
    fun createsCloudTranslationEngineForHttpsEndpoint() {
        val engine = HttpDialogueTranslationEngine(
            endpoint = "https://translate.example.test/v1/translate",
            bearerToken = "test-token"
        )

        assertEquals("cloud-translation-http", engine.engineId)
        assertEquals(DubbingMode.CLOUD, engine.mode)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonHttpsEndpoint() {
        HttpDialogueTranslationEngine(
            endpoint = "http://translate.example.test/translate",
            bearerToken = "test-token"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankBearerToken() {
        HttpDialogueTranslationEngine(
            endpoint = "https://translate.example.test/translate",
            bearerToken = " "
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveTimeout() {
        HttpDialogueTranslationEngine(
            endpoint = "https://translate.example.test/translate",
            bearerToken = "test-token",
            readTimeoutMs = 0
        )
    }
}

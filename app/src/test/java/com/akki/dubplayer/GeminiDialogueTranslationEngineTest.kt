package com.akki.dubplayer

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GeminiDialogueTranslationEngineTest {

    @Test
    fun parsesStructuredGeminiTranslationResponse() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"{\"translations\":[{\"id\":\"segment-0\",\"text\":\"हमें अभी निकलना चाहिए।\"},{\"id\":\"segment-1\",\"text\":\"मैं तैयार हूँ।\"}]}"}]}}]}"""

        val result = parseGeminiTranslationResponse(body)

        assertEquals(
            mapOf(
                "segment-0" to "हमें अभी निकलना चाहिए।",
                "segment-1" to "मैं तैयार हूँ।"
            ),
            result.translations
        )
    }

    @Test
    fun ignoresNonTextMetadataAndParsesTextPart() {
        val body = """{"usageMetadata":{"promptTokenCount":10},"candidates":[{"content":{"role":"model","parts":[{"thought":true},{"text":"{\"translations\":[{\"id\":\"segment-0\",\"text\":\"नमस्ते।\"}]}"}]}}]}"""

        assertEquals(
            mapOf("segment-0" to "नमस्ते।"),
            parseGeminiTranslationResponse(body).translations
        )
    }

    @Test
    fun rejectsEmptyCandidateList() {
        assertThrows(IOException::class.java) {
            parseGeminiTranslationResponse("""{"candidates":[]}""")
        }
    }

    @Test
    fun rejectsDuplicateDialogueIds() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"{\"translations\":[{\"id\":\"segment-0\",\"text\":\"पहला\"},{\"id\":\"segment-0\",\"text\":\"दूसरा\"}]}"}]}}]}"""

        assertThrows(IOException::class.java) {
            parseGeminiTranslationResponse(body)
        }
    }

    @Test
    fun rejectsBlankTranslationText() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"{\"translations\":[{\"id\":\"segment-0\",\"text\":\"   \"}]}"}]}}]}"""

        assertThrows(IOException::class.java) {
            parseGeminiTranslationResponse(body)
        }
    }

    @Test
    fun rejectsMalformedGeminiResponse() {
        assertThrows(Exception::class.java) {
            parseGeminiTranslationResponse("""{"candidates":[{"content":""")
        }
    }

    @Test
    fun validatesGeminiConfigurationWithoutNetworkAccess() {
        val engine = GeminiDialogueTranslationEngine(
            apiKey = "unit-test-key",
            model = "gemini-test-model"
        )

        assertEquals("google-gemini-dialogue-translation", engine.engineId)
        assertEquals(DubbingMode.CLOUD, engine.mode)
    }

    @Test
    fun rejectsBlankApiKey() {
        assertThrows(IllegalArgumentException::class.java) {
            GeminiDialogueTranslationEngine(apiKey = " ")
        }
    }

    @Test
    fun rejectsInvalidModelName() {
        assertThrows(IllegalArgumentException::class.java) {
            GeminiDialogueTranslationEngine(apiKey = "unit-test-key", model = "bad/model")
        }
    }

    @Test
    fun rejectsInvalidTimeouts() {
        assertThrows(IllegalArgumentException::class.java) {
            GeminiDialogueTranslationEngine(apiKey = "unit-test-key", readTimeoutMs = 0)
        }
    }
}

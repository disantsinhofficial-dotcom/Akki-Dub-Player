package com.akki.dubplayer

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTPS JSON adapter for a separately hosted dialogue-translation service.
 * The app supplies credentials at runtime; this class never stores or logs them.
 */
class HttpDialogueTranslationEngine(
    private val endpoint: String,
    private val bearerTokenProvider: suspend () -> String,
    private val appCheckTokenProvider: suspend () -> String,
    override val engineId: String = "cloud-translation-http",
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000
) : DialogueTranslationEngine {

    override val mode: DubbingMode = DubbingMode.CLOUD

    init {
        val parsed = URL(endpoint)
        require(parsed.protocol.equals("https", ignoreCase = true)) {
            "Dialogue translation endpoint must use HTTPS"
        }
        require(parsed.host.isNotBlank()) { "Dialogue translation endpoint host is required" }
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) { "Network timeouts must be positive" }
    }

    override suspend fun translate(
        request: DialogueTranslationRequest
    ): DialogueTranslationResponse = withContext(Dispatchers.IO) {
        val bearerToken = bearerTokenProvider()
        val appCheckToken = appCheckTokenProvider()
        validateTranslationAuthTokens(bearerToken, appCheckToken)
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("X-Firebase-AppCheck", appCheckToken)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }

        try {
            val payload = buildRequestJson(request)
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw DialogueTranslationHttpException(
                    status,
                    "Translation service returned HTTP $status: ${body.take(500)}"
                )
            }
            parseResponse(body, request.segments.map { it.id })
        } finally {
            connection.disconnect()
        }
    }

    private fun buildRequestJson(request: DialogueTranslationRequest): String = buildString {
        append("{\"source_language_tag\":")
        appendJsonString(request.sourceLanguageTag)
        append(",\"target_language_tag\":")
        appendJsonString(request.targetLanguageTag)
        append(",\"segments\":[")
        request.segments.forEachIndexed { index, segment ->
            if (index > 0) append(',')
            append("{\"id\":")
            appendJsonString(segment.id)
            append(",\"text\":")
            appendJsonString(segment.text)
            append('}')
        }
        append("]}")
    }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) {
                    append("\\u")
                    append(char.code.toString(16).padStart(4, '0'))
                } else append(char)
            }
        }
        append('"')
    }

    private fun parseResponse(
        body: String,
        expectedIds: List<String>
    ): DialogueTranslationResponse {
        val reader = JsonReader(body.reader()).apply { isLenient = false }
        val translations = linkedMapOf<String, String>()
        try {
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "translations" -> {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val id = reader.nextName()
                            if (reader.peek() == JsonToken.NULL) {
                                reader.nextNull()
                                throw IllegalArgumentException("Translation service returned null text for $id")
                            }
                            val value = reader.nextString()
                            require(translations.put(id, value) == null) {
                                "Translation service returned duplicate segment ID: $id"
                            }
                        }
                        reader.endObject()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (translations.isEmpty()) throw IOException("Translation service returned no translations")
            validateTranslationResponseIds(translations, expectedIds)
            return DialogueTranslationResponse(translations)
        } finally {
            reader.close()
        }
    }
}

internal fun validateTranslationAuthTokens(bearerToken: String, appCheckToken: String) {
    if (bearerToken.isBlank()) throw IOException("Firebase ID token is unavailable")
    if (appCheckToken.isBlank()) throw IOException("Firebase App Check token is unavailable")
}

internal fun validateTranslationResponseIds(
    translations: Map<String, String>,
    expectedIds: List<String>
) {
    if (expectedIds.size != expectedIds.toSet().size) {
        throw IOException("Translation request contains duplicate segment IDs")
    }
    val expected = expectedIds.toSet()
    val missing = expected - translations.keys
    val unexpected = translations.keys - expected
    if (missing.isNotEmpty() || unexpected.isNotEmpty()) {
        throw IOException("Translation service returned mismatched segment IDs")
    }
}

class DialogueTranslationHttpException(
    val statusCode: Int,
    message: String
) : IOException(message)

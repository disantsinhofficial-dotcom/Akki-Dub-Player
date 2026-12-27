package com.akki.dubplayer

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Direct Gemini Developer API adapter for dialogue translation.
 *
 * The API key is supplied at runtime and is never persisted or logged by this class.
 * For production distribution, prefer routing requests through an authenticated backend
 * so a shared application API key is not embedded in a client app.
 */
class GeminiDialogueTranslationEngine(
    private val apiKey: String,
    private val model: String = DEFAULT_MODEL,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 90_000
) : DialogueTranslationEngine {

    override val engineId: String = "google-gemini-dialogue-translation"
    override val mode: DubbingMode = DubbingMode.CLOUD

    init {
        require(apiKey.isNotBlank()) { "Gemini API key is required" }
        require(model.matches(Regex("[A-Za-z0-9._-]+"))) { "Gemini model name is invalid" }
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) { "Network timeouts must be positive" }
    }

    override suspend fun translate(
        request: DialogueTranslationRequest
    ): DialogueTranslationResponse = withContext(Dispatchers.IO) {
        val endpoint = URL("$BASE_URL/${URLEncoder.encode(model, "UTF-8")}:generateContent")
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            val payload = buildRequestJson(request)
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val safeBody = body.replace(apiKey, "[redacted]").take(500)
                throw GeminiTranslationHttpException(
                    status,
                    "Gemini API returned HTTP $status: $safeBody"
                )
            }
            parseResponse(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun buildRequestJson(request: DialogueTranslationRequest): String {
        val prompt = buildString {
            append("Translate the following movie dialogue from ")
            append(request.sourceLanguageTag)
            append(" into natural spoken Hindi (")
            append(request.targetLanguageTag)
            append("). Preserve meaning, emotion, character intent, and conversational tone. ")
            append("Keep each segment ID unchanged. Do not add explanations or omit any segment. ")
            append("Return only JSON matching the required schema.\n")
            request.segments.forEach { segment ->
                append(segment.id)
                append(": ")
                append(segment.text)
                append('\n')
            }
        }
        return buildString {
            append("{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":")
            appendJsonString(prompt)
            append("}]}],")
            append("\"generationConfig\":{")
            append("\"responseMimeType\":\"application/json\",")
            append("\"responseJsonSchema\":{")
            append("\"type\":\"OBJECT\",")
            append("\"properties\":{\"translations\":{")
            append("\"type\":\"ARRAY\",\"items\":{")
            append("\"type\":\"OBJECT\",\"properties\":{")
            append("\"id\":{\"type\":\"STRING\"},")
            append("\"text\":{\"type\":\"STRING\"}},")
            append("\"required\":[\"id\",\"text\"]")
            append("}}},\"required\":[\"translations\"]}}}")
        }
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

    private fun parseResponse(body: String): DialogueTranslationResponse =
        parseGeminiTranslationResponse(body)

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    }
}

internal fun parseGeminiTranslationResponse(body: String): DialogueTranslationResponse {
    try {
        val root = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject
            ?: throw IOException("Gemini returned an invalid translation response")
        val candidates = root.getAsJsonArray("candidates")
            ?: throw IOException("Gemini returned no candidates")
        if (candidates.size() == 0) throw IOException("Gemini returned no candidates")

        val translations = linkedMapOf<String, String>()
        val firstCandidate = candidates[0].takeIf { it.isJsonObject }?.asJsonObject
            ?: throw IOException("Gemini returned an invalid candidate")
        val parts = firstCandidate.getAsJsonObject("content")?.getAsJsonArray("parts")
            ?: throw IOException("Gemini returned no translated dialogue parts")
        parts.forEach { partElement ->
            if (!partElement.isJsonObject) return@forEach
            val textElement = partElement.asJsonObject.get("text")
            if (textElement == null || !textElement.isJsonPrimitive ||
                !textElement.asJsonPrimitive.isString
            ) return@forEach
            parseGeminiTranslationJson(textElement.asString, translations)
        }
        if (translations.isEmpty()) throw IOException("Gemini returned no translated dialogue")
        return DialogueTranslationResponse(translations)
    } catch (error: JsonParseException) {
        throw IOException("Gemini returned malformed translation JSON", error)
    } catch (error: IllegalStateException) {
        throw IOException("Gemini returned an invalid translation response", error)
    }
}

private fun parseGeminiTranslationJson(json: String, output: MutableMap<String, String>) {
    try {
        val root = JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject
            ?: throw IOException("Gemini returned invalid structured translation JSON")
        val translations = root.getAsJsonArray("translations")
            ?: throw IOException("Gemini returned no translations array")
        translations.forEach { item ->
            val obj = item.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw IOException("Gemini returned an invalid translation item")
            val idElement = obj.get("id")
            val textElement = obj.get("text")
            val id = idElement?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.takeIf { it.isNotBlank() }
                ?: throw IOException("Gemini returned a translation without an ID")
            val translatedText = textElement
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IOException("Gemini returned empty translated text for $id")
            if (output.put(id, translatedText) != null) {
                throw IOException("Gemini returned duplicate translation ID: $id")
            }
        }
    } catch (error: JsonParseException) {
        throw IOException("Gemini returned malformed structured translation JSON", error)
    } catch (error: IllegalStateException) {
        throw IOException("Gemini returned invalid structured translation JSON", error)
    }
}

class GeminiTranslationHttpException(
    val statusCode: Int,
    message: String
) : IOException(message)

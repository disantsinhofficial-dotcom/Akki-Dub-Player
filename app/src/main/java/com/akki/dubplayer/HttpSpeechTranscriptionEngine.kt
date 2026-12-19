package com.akki.dubplayer

import android.util.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * HTTPS multipart adapter for a self-hosted speech-to-text service.
 *
 * The service contract is documented in docs/speech-transcription-api.md.
 * Credentials are supplied by the caller and are never persisted or logged here.
 */
class HttpSpeechTranscriptionEngine(
    private val endpoint: String,
    private val bearerToken: String,
    override val engineId: String = "cloud-http",
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 180_000
) : SpeechTranscriptionEngine {

    override val mode: DubbingMode = DubbingMode.CLOUD

    init {
        val parsed = URL(endpoint)
        require(parsed.protocol.equals("https", ignoreCase = true)) {
            "Speech transcription endpoint must use HTTPS"
        }
        require(parsed.host.isNotBlank()) { "Speech transcription endpoint host is required" }
        require(bearerToken.isNotBlank()) { "Speech transcription authorization token is required" }
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) { "Network timeouts must be positive" }
    }

    override suspend fun transcribe(
        request: SpeechTranscriptionRequest
    ): SpeechTranscriptionResponse = withContext(Dispatchers.IO) {
        val audioFile = File(request.audioFilePath)
        require(audioFile.isFile && audioFile.canRead()) {
            "Transcription audio file is missing or unreadable"
        }

        val boundary = "AkkiDub-${UUID.randomUUID()}"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }

        try {
            connection.outputStream.buffered().use { output ->
                fun field(name: String, value: String) {
                    output.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                    output.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray(Charsets.UTF_8))
                    output.write(value.toByteArray(Charsets.UTF_8))
                    output.write("\r\n".toByteArray(Charsets.UTF_8))
                }

                field("language_tag", request.languageTag)
                field("chunk_start_ms", request.chunkStartMs.toString())
                field("chunk_end_ms", request.chunkEndMs.toString())
                output.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                output.write(
                    "Content-Disposition: form-data; name=\"audio_file\"; filename=\"audio.m4a\"\r\n".toByteArray(Charsets.UTF_8)
                )
                output.write("Content-Type: audio/mp4\r\n\r\n".toByteArray(Charsets.UTF_8))
                audioFile.inputStream().buffered().use { input -> input.copyTo(output) }
                output.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode
            val responseStream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val responseBody = responseStream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()

            if (status !in 200..299) {
                throw SpeechTranscriptionHttpException(
                    statusCode = status,
                    message = "Speech service returned HTTP $status: ${responseBody.take(500)}"
                )
            }
            parseResponse(responseBody)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseResponse(body: String): SpeechTranscriptionResponse {
        val reader = JsonReader(body.reader())
        reader.isLenient = false
        var language: String? = null
        val dialogue = mutableListOf<TranscribedDialogue>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "detected_language_tag" -> {
                    language = if (reader.peek() == android.util.JsonToken.NULL) {
                        reader.nextNull()
                        null
                    } else reader.nextString()
                }
                "segments" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var start: Long? = null
                        var end: Long? = null
                        var text: String? = null
                        var confidence: Float? = null
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "start_ms" -> start = reader.nextLong()
                                "end_ms" -> end = reader.nextLong()
                                "text" -> text = reader.nextString()
                                "confidence" -> confidence = if (reader.peek() == android.util.JsonToken.NULL) {
                                    reader.nextNull()
                                    null
                                } else reader.nextDouble().toFloat()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (start == null || end == null || text.isNullOrBlank()) {
                            throw IllegalArgumentException("Speech service returned an incomplete segment")
                        }
                        if (start < 0L || end <= start || confidence?.let { it !in 0f..1f } == true) {
                            throw IllegalArgumentException("Speech service returned invalid segment timing or confidence")
                        }
                        dialogue += TranscribedDialogue(start, end, text.trim(), confidence)
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        reader.close()
        return SpeechTranscriptionResponse(language, dialogue)
    }
}

class SpeechTranscriptionHttpException(
    val statusCode: Int,
    message: String
) : java.io.IOException(message)

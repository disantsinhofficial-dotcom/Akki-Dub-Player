package com.akki.dubplayer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Installs the quantized English-only Whisper Tiny model outside the APK.
 *
 * The model is downloaded from the Sherpa-ONNX project's published Hugging
 * Face repository. Each file is written to a temporary sibling and atomically
 * renamed only after a complete successful response.
 */
class WhisperTinyEnglishModelStore(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 180_000
) {
    init {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0)
    }

    suspend fun install(
        modelRoot: File,
        onProgress: (fileName: String, downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _, _ -> }
    ): WhisperTinyEnglishModelFiles = withContext(Dispatchers.IO) {
        require(modelRoot.exists() || modelRoot.mkdirs()) {
            "Could not create the offline speech model directory."
        }
        require(modelRoot.isDirectory) { "Offline speech model path is not a directory." }

        MODEL_FILES.forEach { file ->
            val target = File(modelRoot, file.name)
            if (target.isFile && target.length() > 0L) return@forEach
            downloadAtomically(file, target, onProgress)
        }

        WhisperTinyEnglishModelFiles(
            encoder = File(modelRoot, ENCODER_FILE),
            decoder = File(modelRoot, DECODER_FILE),
            tokens = File(modelRoot, TOKENS_FILE)
        ).also {
            check(it.isInstalled) { "Offline speech model installation is incomplete." }
        }
    }

    private suspend fun downloadAtomically(
        model: ModelFile,
        destination: File,
        onProgress: (String, Long, Long?) -> Unit
    ) {
        val coroutineContext = currentCoroutineContext()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        temporary.delete()
        val connection = (URL(model.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Akki-Dub-Player")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IOException("Model download failed with HTTP $status.")
            }
            val totalBytes = connection.contentLengthLong.takeIf { it > 0L }
            var downloaded = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(model.name, downloaded, totalBytes)
                    }
                    output.flush()
                }
            }
            if (downloaded <= 0L || (totalBytes != null && downloaded != totalBytes)) {
                throw IOException("Downloaded model file is incomplete: ${model.name}.")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Could not replace the previous model file: ${model.name}.")
            }
            if (!temporary.renameTo(destination)) {
                throw IOException("Could not finalize downloaded model file: ${model.name}.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    data class ModelFile(val name: String, val url: String)

    companion object {
        const val MODEL_DIRECTORY = "sherpa-onnx-whisper-tiny.en"
        const val ENCODER_FILE = "tiny.en-encoder.int8.onnx"
        const val DECODER_FILE = "tiny.en-decoder.int8.onnx"
        const val TOKENS_FILE = "tiny.en-tokens.txt"

        private const val MODEL_REPOSITORY =
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny.en/resolve/main"

        val MODEL_FILES = listOf(
            ModelFile(ENCODER_FILE, "$MODEL_REPOSITORY/$ENCODER_FILE"),
            ModelFile(DECODER_FILE, "$MODEL_REPOSITORY/$DECODER_FILE"),
            ModelFile(TOKENS_FILE, "$MODEL_REPOSITORY/$TOKENS_FILE")
        )

        private const val DEFAULT_BUFFER_SIZE = 64 * 1024
    }
}

data class WhisperTinyEnglishModelFiles(
    val encoder: File,
    val decoder: File,
    val tokens: File
) {
    val isInstalled: Boolean
        get() = encoder.isFile && encoder.length() > 0L &&
            decoder.isFile && decoder.length() > 0L &&
            tokens.isFile && tokens.length() > 0L
}

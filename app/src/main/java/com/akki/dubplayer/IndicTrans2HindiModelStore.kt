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
import java.security.MessageDigest

/**
 * Downloads the MIT-licensed IndicTrans2 English-to-Indic INT8 model pack outside the APK.
 *
 * Every artifact is pinned by its published byte size and SHA-256. A file is made visible
 * only after both checks pass and the temporary file is atomically renamed. The optional
 * KV-cache decoder is deliberately not included in this first Hindi pack: inference can
 * use the base decoder, avoiding an additional ~194 MB download.
 *
 * This store only prepares verified model files; it does not claim that translation is
 * available until the ONNX inference adapter is integrated.
 */
class IndicTrans2HindiModelStore(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 300_000
) {
    init {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0)
    }

    suspend fun install(
        modelDirectory: File,
        onProgress: (fileName: String, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): IndicTrans2HindiModelFiles = withContext(Dispatchers.IO) {
        require(modelDirectory.exists() || modelDirectory.mkdirs()) {
            "Could not create the offline Hindi translation model directory."
        }
        require(modelDirectory.isDirectory) {
            "Offline Hindi translation model path is not a directory."
        }

        MODEL_FILES.forEach { artifact ->
            val destination = File(modelDirectory, artifact.fileName)
            if (isValidArtifact(destination, artifact)) return@forEach
            downloadAtomically(artifact, destination, onProgress)
        }

        val files = IndicTrans2HindiModelFiles.fromDirectory(modelDirectory)
        check(files.isInstalled) { "Offline Hindi translation model installation is incomplete." }
        files
    }

    /** Rechecks every artifact digest; call off the main thread for this ~284 MB pack. */
    fun isInstalled(modelDirectory: File): Boolean =
        MODEL_FILES.all { isValidArtifact(File(modelDirectory, it.fileName), it) }

    internal fun isValidArtifact(file: File, artifact: ModelArtifact): Boolean {
        if (!file.isFile || file.length() != artifact.sizeBytes) return false
        return sha256(file) == artifact.sha256
    }

    private suspend fun downloadAtomically(
        artifact: ModelArtifact,
        destination: File,
        onProgress: (String, Long, Long) -> Unit
    ) {
        val context = currentCoroutineContext()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        temporary.delete()
        val connection = (URL(artifact.url).openConnection() as HttpURLConnection).apply {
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
                throw IOException("Hindi translation model download failed with HTTP $status.")
            }
            val contentLength = connection.contentLengthLong
            if (contentLength > 0L && contentLength != artifact.sizeBytes) {
                throw IOException("Unexpected content length for ${artifact.fileName}.")
            }

            var downloaded = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(artifact.fileName, downloaded, artifact.sizeBytes)
                    }
                    output.flush()
                }
            }

            if (!isValidArtifact(temporary, artifact)) {
                throw IOException("Downloaded Hindi translation model failed size or SHA-256 verification: ${artifact.fileName}.")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Could not replace the previous model file: ${artifact.fileName}.")
            }
            if (!temporary.renameTo(destination)) {
                throw IOException("Could not finalize Hindi translation model file: ${artifact.fileName}.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    data class ModelArtifact(
        val fileName: String,
        val url: String,
        val sizeBytes: Long,
        val sha256: String
    ) {
        init {
            require(fileName.isNotBlank() && !fileName.contains('/') && !fileName.contains('\\'))
            require(url.startsWith("https://"))
            require(sizeBytes > 0L)
            require(sha256.matches(Regex("[0-9a-f]{64}")))
        }
    }

    companion object {
        const val MODEL_DIRECTORY = "indictrans2-en-hi-int8"
        const val ENCODER_FILE = "mt-en-hi-encoder.int8.onnx"
        const val DECODER_FILE = "mt-en-hi-decoder.int8.onnx"
        const val SOURCE_BPE_FILE = "mt-en-hi-bpe-src.tsv"
        const val TARGET_BPE_FILE = "mt-en-hi-bpe-tgt.tsv"
        const val META_FILE = "mt-en-hi-meta.json"

        // Published by the iTantra model manifest; SHA-256 is checked before installation.
        val MODEL_FILES = listOf(
            ModelArtifact(
                ENCODER_FILE,
                "https://huggingface.co/RaunakSaha/echobharat-models/resolve/main/mt/hi/mt-en-hi-encoder.int8.onnx",
                74_761_536L,
                "e3af222c3235519a6a87e67e19482f927badd643b1fedc76dd0f39d6209ab8b1"
            ),
            ModelArtifact(
                DECODER_FILE,
                "https://huggingface.co/RaunakSaha/echobharat-models/resolve/main/mt/hi/mt-en-hi-decoder.int8.onnx",
                203_668_211L,
                "4eccdf167bf8da2d70a031f89c75472a72ba20e849afe89b87e195f9ac5025a3"
            ),
            ModelArtifact(
                SOURCE_BPE_FILE,
                "https://huggingface.co/RaunakSaha/echobharat-models/resolve/main/mt/hi/mt-en-hi-bpe-src.tsv",
                654_754L,
                "6835801f9bc559e0328208f2bed03dfc6131ea43a665f38e0d157850b47ff048"
            ),
            ModelArtifact(
                TARGET_BPE_FILE,
                "https://huggingface.co/RaunakSaha/echobharat-models/resolve/main/mt/hi/mt-en-hi-bpe-tgt.tsv",
                3_661_598L,
                "aa6dcca9807f91ef1045701bdd9b1ed4e39ef287a73c915b4fcd4a11692e253d"
            ),
            ModelArtifact(
                META_FILE,
                "https://huggingface.co/RaunakSaha/echobharat-models/resolve/main/mt/hi/mt-en-hi-meta.json",
                217L,
                "0f525caee0153934369dfd700b359f1d88600812b3506fcdb4f01725ab0bda6e"
            )
        )

        private const val BUFFER_BYTES = 64 * 1024
    }
}

data class IndicTrans2HindiModelFiles(
    val encoder: File,
    val decoder: File,
    val sourceBpe: File,
    val targetBpe: File,
    val metadata: File
) {
    val isInstalled: Boolean
        get() = listOf(encoder, decoder, sourceBpe, targetBpe, metadata)
            .all { it.isFile && it.length() > 0L }

    companion object {
        fun fromDirectory(directory: File) = IndicTrans2HindiModelFiles(
            encoder = File(directory, IndicTrans2HindiModelStore.ENCODER_FILE),
            decoder = File(directory, IndicTrans2HindiModelStore.DECODER_FILE),
            sourceBpe = File(directory, IndicTrans2HindiModelStore.SOURCE_BPE_FILE),
            targetBpe = File(directory, IndicTrans2HindiModelStore.TARGET_BPE_FILE),
            metadata = File(directory, IndicTrans2HindiModelStore.META_FILE)
        )
    }
}

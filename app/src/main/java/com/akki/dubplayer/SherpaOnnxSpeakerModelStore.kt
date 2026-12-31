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
 * Installs the English VoxCeleb speaker-embedding model outside the APK.
 * The published GitHub release digest is checked before an atomic install.
 */
class SherpaOnnxSpeakerModelStore(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 180_000
) {
    init {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0)
    }

    suspend fun install(
        modelDirectory: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(modelDirectory.exists() || modelDirectory.mkdirs()) {
            "Could not create speaker model directory."
        }
        require(modelDirectory.isDirectory) { "Speaker model path is not a directory." }

        val destination = File(modelDirectory, MODEL_FILE_NAME)
        if (isValidModel(destination)) return@withContext destination

        val temporary = File(modelDirectory, "$MODEL_FILE_NAME.download")
        temporary.delete()
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Akki-Dub-Player")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Speaker model download failed with HTTP $status.")
            val total = connection.contentLengthLong.takeIf { it > 0L }
            var downloaded = 0L
            val context = currentCoroutineContext()
            connection.inputStream.buffered().use { input ->
                FileOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(downloaded, total)
                    }
                    output.flush()
                }
            }
            if (downloaded != MODEL_SIZE_BYTES || !isValidModel(temporary)) {
                throw IOException("Downloaded speaker model failed size or SHA-256 verification.")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Could not replace the previous speaker model.")
            }
            if (!temporary.renameTo(destination)) {
                throw IOException("Could not finalize the speaker model download.")
            }
            destination
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    fun isValidModel(file: File): Boolean {
        if (!file.isFile || file.length() != MODEL_SIZE_BYTES) return false
        return sha256(file) == MODEL_SHA256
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

    companion object {
        const val MODEL_DIRECTORY = "sherpa-onnx-speaker-en"
        const val MODEL_FILE_NAME = "3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"
        const val MODEL_SIZE_BYTES = 29_596_979L
        const val MODEL_SHA256 = "98daf9bcf1c8abf3db374fec4c27a5eda7c58705bb3f180d057b085a72a88bb5"
        const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/$MODEL_FILE_NAME"
        private const val BUFFER_BYTES = 64 * 1024
    }
}

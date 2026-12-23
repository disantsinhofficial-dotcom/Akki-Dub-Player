package com.akki.dubplayer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Connects the existing PCM mixer, Android AAC encoder and MP4 muxer into one
 * export operation. The caller owns creation of the three writable/readable
 * document URIs and supplies the already mixed PCM produced by Pcm16DubbingMixer.
 */
class DubbingExportPipeline(
    private val aacEncoder: AndroidAacEncoder = AndroidAacEncoder(),
    private val mp4Muxer: AndroidMp4Muxer = AndroidMp4Muxer()
) {
    suspend fun export(
        context: Context,
        request: DubbingExportRequest,
        mixedAudio: Pcm16MixResult
    ): DubbingExportResult {
        val sourceVideo = Uri.parse(request.sourceVideoUri)
        val intermediateAac = Uri.parse(request.intermediateAacUri)
        val outputMp4 = Uri.parse(request.outputMp4Uri)

        try {
            currentCoroutineContext().ensureActive()
            val audioResult = aacEncoder.encode(
                context = context,
                mix = mixedAudio,
                outputM4aUri = intermediateAac
            )
            currentCoroutineContext().ensureActive()
            val muxResult = mp4Muxer.mux(
                context = context,
                sourceVideoUri = sourceVideo,
                hindiAacUri = intermediateAac,
                outputMp4Uri = outputMp4
            )
            return DubbingExportResult(audioResult, muxResult)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            // The intermediate AAC is temporary; keep the final MP4 untouched.
            runCatching {
                context.applicationContext.contentResolver.delete(intermediateAac, null, null)
            }
        }
    }
}

/** URI contract for a single export; all three destinations must be distinct. */
data class DubbingExportRequest(
    val sourceVideoUri: String,
    val intermediateAacUri: String,
    val outputMp4Uri: String
) {
    init {
        require(sourceVideoUri.isNotBlank()) { "Source video URI is required." }
        require(intermediateAacUri.isNotBlank()) { "Temporary AAC URI is required." }
        require(outputMp4Uri.isNotBlank()) { "Output MP4 URI is required." }
        require(
            setOf(sourceVideoUri, intermediateAacUri, outputMp4Uri).size == 3
        ) { "Source, temporary AAC and output MP4 URIs must be different." }
    }
}

data class DubbingExportResult(
    val audio: AacEncodeResult,
    val mux: Mp4MuxResult
)

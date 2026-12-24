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

    /**
     * Streaming export path. PCM chunks are pushed into the bounded AAC
     * encoder and the resulting temporary AAC is muxed with the source video.
     */

    /** Connects the bounded streaming mixer directly to the AAC/MP4 export path. */
    suspend fun exportMixedChunks(
        context: Context,
        request: DubbingExportRequest,
        originalFrameCount: Long,
        sampleRateHz: Int,
        channelCount: Int,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>,
        chunkFrames: Int = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES,
        readOriginal: suspend (startFrame: Long, frameCount: Int) -> ShortArray
    ): DubbingExportResult {
        require(dialogueAudio.map { it.dialogueId }.distinct().size == dialogueAudio.size) {
            "Decoded dialogue IDs must be unique."
        }
        val audioById = dialogueAudio.associateBy { it.dialogueId }
        require(audioById.keys == manifest.clips.map { it.dialogueId }.toSet()) {
            "Decoded dialogue audio must match the render manifest."
        }
        val totalFrames = maxOf(
            originalFrameCount,
            manifest.clips.maxOfOrNull { clip ->
                val decoded = audioById.getValue(clip.dialogueId)
                require(decoded.sampleRateHz == sampleRateHz && decoded.channelCount == channelCount) {
                    "Decoded dialogue format must match the streaming output."
                }
                val sourceFrames = decoded.samples.size / channelCount
                val outputFrames = kotlin.math.ceil(
                    sourceFrames.toDouble() / clip.playbackSpeed.toDouble()
                ).toLong()
                val startFrame = Math.multiplyExact(clip.timelineStartMs, sampleRateHz.toLong()) / 1_000L
                Math.addExact(startFrame, outputFrames)
            } ?: 0L
        )
        return exportStreaming(
            context = context,
            request = request,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            totalFrames = totalFrames
        ) { emit ->
            Pcm16StreamingMixer.mixToChunks(
                originalFrameCount = originalFrameCount,
                sampleRateHz = sampleRateHz,
                channelCount = channelCount,
                manifest = manifest,
                dialogueAudio = dialogueAudio,
                chunkFrames = chunkFrames,
                readOriginal = readOriginal,
                emit = emit
            )
        }
    }

    /**
     * End-to-end file-backed PCM export. Source and dialogue stores remain owned by the caller;
     * only bounded windows are read while mixing and feeding the AAC encoder.
     */
    suspend fun exportFileBacked(
        context: Context,
        request: DubbingExportRequest,
        original: Pcm16FileStore,
        manifest: DubbingRenderManifest,
        dialogueStores: Map<String, Pcm16FileStore>,
        chunkFrames: Int = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES
    ): DubbingExportResult {
        require(dialogueStores.keys == manifest.clips.map { it.dialogueId }.toSet()) {
            "File-backed dialogue stores must match the render manifest."
        }
        require(dialogueStores.values.all {
            it.sampleRateHz == original.sampleRateHz && it.channelCount == original.channelCount
        }) { "All PCM stores must use the same sample format." }
        val totalFrames = maxOf(
            original.frameCount,
            manifest.clips.maxOfOrNull { clip ->
                val store = dialogueStores.getValue(clip.dialogueId)
                val outputFrames = kotlin.math.ceil(
                    store.frameCount / clip.playbackSpeed.toDouble()
                ).toLong()
                val startFrame = Math.multiplyExact(
                    clip.timelineStartMs,
                    original.sampleRateHz.toLong()
                ) / 1_000L
                Math.addExact(startFrame, outputFrames)
            } ?: 0L
        )
        return exportStreaming(
            context = context,
            request = request,
            sampleRateHz = original.sampleRateHz,
            channelCount = original.channelCount,
            totalFrames = totalFrames
        ) { emit ->
            Pcm16StreamingMixer.mixFileStoresToChunks(
                original = original,
                manifest = manifest,
                dialogueStores = dialogueStores,
                chunkFrames = chunkFrames,
                emit = emit
            )
        }
    }

    suspend fun exportStreaming(
        context: Context,
        request: DubbingExportRequest,
        sampleRateHz: Int,
        channelCount: Int,
        totalFrames: Long,
        producePcmChunks: suspend (suspend (Pcm16AudioChunk) -> Unit) -> Unit
    ): DubbingExportResult {
        val sourceVideo = Uri.parse(request.sourceVideoUri)
        val intermediateAac = Uri.parse(request.intermediateAacUri)
        val outputMp4 = Uri.parse(request.outputMp4Uri)
        try {
            currentCoroutineContext().ensureActive()
            val audioResult = aacEncoder.encodeChunks(
                context = context,
                sampleRateHz = sampleRateHz,
                channelCount = channelCount,
                totalFrames = totalFrames,
                outputM4aUri = intermediateAac,
                produce = producePcmChunks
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
            runCatching {
                context.applicationContext.contentResolver.delete(intermediateAac, null, null)
            }
        }
    }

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

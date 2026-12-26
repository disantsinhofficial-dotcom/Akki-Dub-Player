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
    private val mp4Muxer: AndroidMp4Muxer = AndroidMp4Muxer(),
    private val movieAudioDecoder: MovieAudioPcmDecoder = MovieAudioPcmDecoder()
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
        DubbingExportPreflight.validate(request, manifest)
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
     * Full URI-to-MP4 orchestration: decode movie and synthesized dialogue audio to
     * temporary PCM files, stream-mix bounded windows, encode AAC and mux the video.
     * All temporary PCM stores are deleted on success, failure, or cancellation.
     */
    suspend fun exportFromUris(
        context: Context,
        request: DubbingExportRequest,
        manifest: DubbingRenderManifest,
        chunkFrames: Int = Pcm16StreamingMixer.DEFAULT_CHUNK_FRAMES
    ): DubbingExportResult {
        DubbingExportPreflight.validate(request, manifest)
        val stores = mutableListOf<Pcm16FileStore>()
        try {
            currentCoroutineContext().ensureActive()
            val cacheDirectory = java.io.File(context.cacheDir, "dubbing-pcm")
            val original = movieAudioDecoder.decodeToFile(
                context = context,
                sourceUri = Uri.parse(request.sourceVideoUri),
                cacheDirectory = cacheDirectory
            )
            stores += original
            val dialogueStores = LinkedHashMap<String, Pcm16FileStore>()
            manifest.clips.forEach { clip ->
                currentCoroutineContext().ensureActive()
                val dialogue = movieAudioDecoder.decodeToFile(
                    context = context,
                    sourceUri = Uri.parse(clip.audioUri),
                    cacheDirectory = cacheDirectory
                )
                stores += dialogue
                require(dialogue.sampleRateHz == original.sampleRateHz &&
                    dialogue.channelCount == original.channelCount) {
                    "Dialogue PCM format must match the movie audio: ${clip.dialogueId}"
                }
                dialogueStores[clip.dialogueId] = dialogue
            }
            return exportFileBacked(
                context = context,
                request = request,
                original = original,
                manifest = manifest,
                dialogueStores = dialogueStores,
                chunkFrames = chunkFrames
            )
        } finally {
            deleteTemporaryPcmStores(stores) { store -> store.delete() }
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
        DubbingExportPreflight.validate(request, manifest)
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
        var exportCompleted = false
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
            exportCompleted = true
            return DubbingExportResult(audioResult, muxResult)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            cleanupDubbingExportArtifacts(intermediateAac, outputMp4, exportCompleted) { uri ->
                context.applicationContext.contentResolver.delete(uri, null, null)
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

        var exportCompleted = false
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
            exportCompleted = true
            return DubbingExportResult(audioResult, muxResult)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            cleanupDubbingExportArtifacts(intermediateAac, outputMp4, exportCompleted) { uri ->
                context.applicationContext.contentResolver.delete(uri, null, null)
            }
        }
    }
}

/**
 * Always removes the temporary AAC. A partial MP4 is removed only when export
 * did not complete; cleanup failures are isolated so both artifacts are attempted.
 */
internal fun <T> cleanupDubbingExportArtifacts(
    intermediateAudio: T,
    outputVideo: T,
    exportCompleted: Boolean,
    delete: (T) -> Unit
) {
    runCatching { delete(intermediateAudio) }
    if (!exportCompleted) runCatching { delete(outputVideo) }
}

/**
 * Deletes owned temporary PCM stores in reverse creation order. A failed deletion
 * must not prevent cleanup attempts for the remaining stores.
 */
internal fun <T> deleteTemporaryPcmStores(
    stores: List<T>,
    delete: (T) -> Unit
) {
    stores.asReversed().forEach { store ->
        runCatching { delete(store) }
    }
}

/** Validates manifest identity and timeline metadata before any decoding or allocation. */
internal object DubbingExportPreflight {
    fun validate(request: DubbingExportRequest, manifest: DubbingRenderManifest) {
        require(manifest.projectId.isNotBlank()) { "Render manifest project ID is required." }
        require(manifest.sourceVideoUri == request.sourceVideoUri) {
            "Render manifest and export request must reference the same source video."
        }
        require(manifest.clips.isNotEmpty()) { "There are no dialogue clips to export." }
        val ids = manifest.clips.map { it.dialogueId }
        require(ids.all { it.isNotBlank() } && ids.distinct().size == ids.size) {
            "Render manifest dialogue IDs must be non-empty and unique."
        }
        manifest.clips.forEach { clip ->
            require(clip.speakerId.isNotBlank() && clip.audioUri.isNotBlank()) {
                "Dialogue ${clip.dialogueId} is missing its speaker or generated audio URI."
            }
            require(clip.timelineStartMs >= 0L && clip.timelineEndMs > clip.timelineStartMs) {
                "Dialogue ${clip.dialogueId} has an invalid render timeline."
            }
            require(clip.sourceDurationMs > 0L) {
                "Dialogue ${clip.dialogueId} has an invalid source audio duration."
            }
            require(clip.playbackSpeed.isFinite() && clip.playbackSpeed >= 1f) {
                "Dialogue ${clip.dialogueId} has an invalid playback speed."
            }
            require(clip.gain.isFinite() && clip.gain in 0f..2f) {
                "Dialogue ${clip.dialogueId} has an invalid gain."
            }
        }
        require(manifest.originalAudioBaseGain.isFinite() && manifest.originalAudioBaseGain in 0f..2f) {
            "Original audio base gain is invalid."
        }
        var previousStart = -1L
        manifest.originalAudioDuckingWindows.forEach { window ->
            require(window.startMs >= 0L && window.endMs > window.startMs && window.startMs >= previousStart) {
                "Original audio ducking windows must be valid and ordered."
            }
            require(window.gain.isFinite() && window.gain in 0f..2f) {
                "Original audio ducking window gain is invalid."
            }
            previousStart = window.startMs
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

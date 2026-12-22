package com.akki.dubplayer

import android.content.Context
import android.net.Uri
import java.io.OutputStream

/**
 * Coordinates source-audio decoding, PCM mixing, and WAV export.
 *
 * WAV export contains audio only. Video encoding and muxing remain separate
 * renderer stages and are not performed here.
 */
object DubbingPcmRenderPipeline {
    suspend fun decodeAndMix(
        context: Context,
        sourceUri: Uri,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>
    ): Pcm16MixResult {
        val sourceAudio = MovieAudioPcmDecoder().decode(context, sourceUri)
        return mixDecodedSource(sourceUri.toString(), sourceAudio, manifest, dialogueAudio)
    }

    suspend fun decodeMixAndWriteWav(
        context: Context,
        sourceUri: Uri,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>,
        output: OutputStream
    ) {
        val mixed = decodeAndMix(context, sourceUri, manifest, dialogueAudio)
        Pcm16WavWriter.write(mixed, output)
    }

    fun mixDecodedSource(
        sourceUri: String,
        sourceAudio: DecodedMovieAudioPcm,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>
    ): Pcm16MixResult {
        require(sourceUri == manifest.sourceVideoUri) {
            "Render manifest source URI does not match the selected movie"
        }
        return Pcm16DubbingMixer.mix(
            originalAudio = sourceAudio.samples,
            sampleRateHz = sourceAudio.sampleRateHz,
            channelCount = sourceAudio.channelCount,
            manifest = manifest,
            dialogueAudio = dialogueAudio
        )
    }

    fun mixAndWriteWav(
        sourceUri: String,
        sourceAudio: DecodedMovieAudioPcm,
        manifest: DubbingRenderManifest,
        dialogueAudio: List<DecodedDialoguePcm>,
        output: OutputStream
    ) {
        val mixed = mixDecodedSource(sourceUri, sourceAudio, manifest, dialogueAudio)
        Pcm16WavWriter.write(mixed, output)
    }
}

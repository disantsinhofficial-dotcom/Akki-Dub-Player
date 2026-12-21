package com.akki.dubplayer

import android.content.Context
import android.net.Uri

/**
 * Coordinates source-audio decoding and PCM mixing for a render manifest.
 *
 * The result is mixed PCM only. Video/audio encoding, muxing, and file export
 * remain separate renderer stages and are not performed here.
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
}

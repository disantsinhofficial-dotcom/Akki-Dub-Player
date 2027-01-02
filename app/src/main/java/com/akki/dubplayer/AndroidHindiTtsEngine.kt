package com.akki.dubplayer

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Android's installed Hindi TTS engine adapter.
 *
 * This is a real on-device/system-provider integration, not a bundled voice model.
 * Offline use is enforced by rejecting voices that require a network connection.
 * The device must have a Hindi voice installed in its system TTS service.
 */
class AndroidHindiTtsEngine(
    context: Context,
    private val requireOfflineVoice: Boolean = true,
    private val initializationTimeoutMs: Long = 20_000L,
    private val synthesisTimeoutMs: Long = 180_000L
) : HindiSpeechSynthesisEngine, HindiSpeechSynthesisArtifactCleaner, AutoCloseable {

    private val appContext = context.applicationContext
    private val mutex = Mutex()
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var initializationFailure: Throwable? = null

    override val engineId: String = "android-system-hindi-tts"
    override val mode: DubbingMode = if (requireOfflineVoice) DubbingMode.OFFLINE else DubbingMode.CLOUD

    init {
        require(initializationTimeoutMs > 0L && synthesisTimeoutMs > 0L) {
            "TTS timeouts must be positive"
        }
    }

    /** Returns the Hindi voices actually exposed by the device's installed TTS engine. */
    suspend fun availableVoices(): List<HindiVoiceProfile> = mutex.withLock {
        val engine = ensureInitialized()
        engine.voices.orEmpty()
            .filter { it.locale.language.equals("hi", ignoreCase = true) }
            .filter { !requireOfflineVoice || !it.isNetworkConnectionRequired }
            .sortedBy { it.name }
            .map { voice ->
                HindiVoiceProfile(
                    id = voice.name,
                    providerId = PROVIDER_ID,
                    languageTag = voice.locale.toLanguageTag(),
                    style = voiceQualityLabel(voice)
                )
            }
    }

    override suspend fun synthesize(request: SpeechSynthesisRequest): SpeechSynthesisResponse =
        mutex.withLock {
            require(request.voiceProfile.providerId == PROVIDER_ID) {
                "The selected voice does not belong to the Android system TTS provider"
            }
            val engine = ensureInitialized()
            val voice = engine.voices.orEmpty().firstOrNull {
                it.name == request.voiceProfile.id &&
                    it.locale.language.equals("hi", ignoreCase = true)
            } ?: throw IllegalArgumentException("The selected Hindi system voice is no longer installed")

            if (requireOfflineVoice && voice.isNetworkConnectionRequired) {
                throw IllegalArgumentException("The selected Hindi voice requires a network connection")
            }

            val output = File(appContext.cacheDir, "akki-hindi-${UUID.randomUUID()}.wav")
            try {
                engine.setVoice(voice)
                val utteranceId = UUID.randomUUID().toString()
                try {
                    withTimeout(synthesisTimeoutMs) {
                        synthesizeToFile(engine, request.text, output, utteranceId)
                    }
                } catch (timeout: TimeoutCancellationException) {
                    throw IOException("Hindi speech synthesis timed out", timeout)
                }

                val duration = withContext(Dispatchers.IO) { readDurationMs(output) }
                SpeechSynthesisResponse(
                    dialogueId = request.dialogueId,
                    audioUri = output.toURI().toString(),
                    durationMs = duration
                )
            } catch (error: Throwable) {
                output.delete()
                throw error
            }
        }

    private suspend fun ensureInitialized(): TextToSpeech {
        tts?.let { return it }
        initializationFailure?.let { throw IOException("Android text-to-speech initialization failed", it) }

        return withTimeout(initializationTimeoutMs) {
            suspendCancellableCoroutine { continuation ->
                lateinit var created: TextToSpeech
                created = TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts = created
                        if (continuation.isActive) continuation.resume(created)
                    } else {
                        val failure = IOException("Android text-to-speech service could not initialize")
                        initializationFailure = failure
                        if (continuation.isActive) continuation.resumeWithException(failure)
                    }
                }
                continuation.invokeOnCancellation {
                    if (continuation.isCancelled) {
                        // The service remains available for a later request; close() owns shutdown.
                    }
                }
            }
        }.also { tts = it }
    }

    private suspend fun synthesizeToFile(
        engine: TextToSpeech,
        text: String,
        output: File,
        utteranceId: String
    ) = suspendCancellableCoroutine<Unit> { continuation ->
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit

            override fun onDone(id: String?) {
                if (id == utteranceId && continuation.isActive) continuation.resume(Unit)
            }

            @Deprecated("Deprecated by Android")
            override fun onError(id: String?) {
                if (id == utteranceId && continuation.isActive) {
                    continuation.resumeWithException(IOException("Android Hindi TTS failed to synthesize audio"))
                }
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId && continuation.isActive) {
                    continuation.resumeWithException(
                        IOException("Android Hindi TTS failed with error code $errorCode")
                    )
                }
            }
        })

        continuation.invokeOnCancellation { engine.stop() }
        val result = engine.synthesizeToFile(text, Bundle(), output, utteranceId)
        if (result != TextToSpeech.SUCCESS && continuation.isActive) {
            continuation.resumeWithException(IOException("Android Hindi TTS rejected the synthesis request"))
        }
    }


    /** Plays a short preview through the selected installed Hindi system voice. */
    suspend fun preview(profile: HindiVoiceProfile, text: String = "नमस्ते! यह आपकी हिंदी आवाज़ का नमूना है।") =
        mutex.withLock {
            require(profile.providerId == PROVIDER_ID) {
                "The selected voice does not belong to the Android system TTS provider"
            }
            require(text.isNotBlank()) { "Preview text cannot be empty" }
            val engine = ensureInitialized()
            val voice = engine.voices.orEmpty().firstOrNull {
                it.name == profile.id && it.locale.language.equals("hi", ignoreCase = true)
            } ?: throw IllegalArgumentException("The selected Hindi voice is no longer installed")
            if (requireOfflineVoice && voice.isNetworkConnectionRequired) {
                throw IllegalArgumentException("The selected Hindi voice requires a network connection")
            }
            engine.setVoice(voice)
            val utteranceId = "akki-preview-${UUID.randomUUID()}"
            withTimeout(synthesisTimeoutMs.coerceAtMost(45_000L)) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) = Unit
                        override fun onDone(id: String?) {
                            if (id == utteranceId && continuation.isActive) continuation.resume(Unit)
                        }
                        @Deprecated("Deprecated by Android")
                        override fun onError(id: String?) {
                            if (id == utteranceId && continuation.isActive) {
                                continuation.resumeWithException(IOException("Hindi voice preview failed"))
                            }
                        }
                        override fun onError(id: String?, errorCode: Int) {
                            if (id == utteranceId && continuation.isActive) {
                                continuation.resumeWithException(IOException("Hindi voice preview failed with code $errorCode"))
                            }
                        }
                    })
                    continuation.invokeOnCancellation { engine.stop() }
                    val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
                    if (result != TextToSpeech.SUCCESS && continuation.isActive) {
                        continuation.resumeWithException(IOException("Android TTS rejected the preview"))
                    }
                }
            }
        }

    private fun readDurationMs(file: File): Long {
        if (!file.isFile || file.length() == 0L) {
            throw IOException("Android Hindi TTS produced an empty audio file")
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: throw IOException("Could not read the generated Hindi audio duration")
            if (duration <= 0L) throw IOException("Generated Hindi audio has an invalid duration")
            duration
        } finally {
            retriever.release()
        }
    }

    private fun voiceQualityLabel(voice: Voice): String = when {
        voice.quality >= Voice.QUALITY_VERY_HIGH -> "very-high"
        voice.quality >= Voice.QUALITY_HIGH -> "high"
        voice.quality >= Voice.QUALITY_NORMAL -> "normal"
        else -> "low"
    }

    /**
     * Deletes only WAV files created by this engine inside this app's cache directory.
     * Other providers' files and user-owned documents are never touched.
     */
    override fun cleanupGeneratedAudio(generated: List<SpeechSynthesisResponse>) {
        val cachePath = appContext.cacheDir.canonicalFile
        generated.forEach { response ->
            val uri = runCatching { java.net.URI(response.audioUri) }.getOrNull() ?: return@forEach
            if (uri.scheme != "file") return@forEach
            val file = runCatching { File(uri).canonicalFile }.getOrNull() ?: return@forEach
            if (file.parentFile == cachePath && file.name.startsWith("akki-hindi-") && file.extension == "wav") {
                runCatching { file.delete() }
            }
        }
    }

    override fun close() {
        tts?.shutdown()
        tts = null
    }

    companion object {
        const val PROVIDER_ID = "android-system-tts"
    }
}

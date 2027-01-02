package com.akki.dubplayer

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer

/** Offline English-to-Hindi IndicTrans2 distilled-200M inference with cacheless greedy decoding. */
class IndicTrans2HindiTranslationEngine private constructor(
    private val encoder: OrtSession,
    private val decoder: OrtSession,
    private val sourceTokenizer: IndicTrans2BpeTokenizer,
    private val targetTokenizer: IndicTrans2BpeTokenizer,
    private val sourceTagId: Int,
    private val targetTagId: Int,
    private val maxSourceTokens: Int
) : DialogueTranslationEngine, Closeable {
    override val engineId = "indictrans2-en-hi-offline"
    override val mode = DubbingMode.OFFLINE
    private val environment = OrtEnvironment.getEnvironment()
    private val inferenceMutex = Mutex()

    override suspend fun translate(request: DialogueTranslationRequest): DialogueTranslationResponse {
        require(normalizeLanguage(request.sourceLanguageTag) == SOURCE_LANGUAGE) {
            "Offline IndicTrans2 currently supports English source dialogue only."
        }
        require(normalizeLanguage(request.targetLanguageTag) == TARGET_LANGUAGE) {
            "Offline IndicTrans2 currently supports Hindi target dialogue only."
        }
        return inferenceMutex.withLock {
            withContext(Dispatchers.Default) {
                val translations = LinkedHashMap<String, String>(request.segments.size)
                for (segment in request.segments) {
                    currentCoroutineContext().ensureActive()
                    translations[segment.id] = translateOne(segment.text)
                }
                DialogueTranslationResponse(translations)
            }
        }
    }

    private fun translateOne(text: String): String {
        require(text.isNotBlank()) { "Cannot translate an empty dialogue segment." }
        val prepared = IndicTransText.preprocess(text, SOURCE_LANGUAGE)
        val pieces = sourceTokenizer.encode(prepared.text)
        val body = sourceBody(pieces, maxSourceTokens)
        val sourceIds = LongArray(body.size + 3)
        sourceIds[0] = sourceTagId.toLong()
        sourceIds[1] = targetTagId.toLong()
        body.forEachIndexed { index, token -> sourceIds[index + 2] = token.toLong() }
        sourceIds[sourceIds.lastIndex] = IndicTrans2BpeTokenizer.EOS.toLong()
        val shape = longArrayOf(1L, sourceIds.size.toLong())

        return OnnxTensor.createTensor(environment, LongBuffer.wrap(sourceIds), shape).use { ids ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(LongArray(sourceIds.size) { 1L }), shape).use { mask ->
                encoder.run(mapOf("input_ids" to ids, "attention_mask" to mask), setOf("last_hidden_state")).use { encoded ->
                    val hidden = encoded.get(0) as OnnxTensor
                    val decoded = decodeCacheless(hidden, mask)
                    IndicTransText.postprocess(targetTokenizer.decode(decoded), TARGET_LANGUAGE, prepared.placeholders)
                        .also { check(it.isNotBlank()) { "Hindi translation returned empty text." } }
                }
            }
        }
    }

    /** Base decoder fallback: no optional KV-cache model is needed or downloaded. */
    private fun decodeCacheless(hidden: OnnxTensor, mask: OnnxTensor): List<Int> {
        var prefix = longArrayOf(DECODER_START_TOKEN.toLong())
        return decodeTokens(MAX_NEW_TOKENS) {
            val next = OnnxTensor.createTensor(
                environment, LongBuffer.wrap(prefix), longArrayOf(1L, prefix.size.toLong())
            ).use { decoderInput ->
                decoder.run(
                    mapOf("input_ids" to decoderInput, "encoder_attention_mask" to mask, "encoder_hidden_states" to hidden),
                    setOf("logits")
                ).use { output -> argmaxLastStep(output.get(0).value) }
            }
            if (next != null && next != IndicTrans2BpeTokenizer.EOS) {
                prefix = prefix.copyOf(prefix.size + 1).also { it[it.lastIndex] = next.toLong() }
            }
            next
        }
    }

    private fun argmaxLastStep(value: Any?): Int? {
        @Suppress("UNCHECKED_CAST")
        val batch = value as? Array<Array<FloatArray>> ?: return null
        val last = batch.firstOrNull()?.lastOrNull() ?: return null
        if (last.isEmpty() || last.any { !it.isFinite() }) return null
        var bestIndex = 0
        var bestValue = Float.NEGATIVE_INFINITY
        for (index in last.indices) if (last[index] > bestValue) {
            bestValue = last[index]
            bestIndex = index
        }
        return bestIndex
    }

    override fun close() {
        runCatching { decoder.close() }
        runCatching { encoder.close() }
    }

    companion object {
        const val SOURCE_LANGUAGE = "en"
        const val TARGET_LANGUAGE = "hi"
        const val SOURCE_FLORES_TAG = "eng_Latn"
        const val TARGET_FLORES_TAG = "hin_Deva"
        const val SOURCE_TAG_ID = 4
        const val TARGET_TAG_ID = 15
        private const val DECODER_START_TOKEN = 2
        private const val MAX_NEW_TOKENS = 128

        /** Refuse silent source truncation: omitted dialogue would corrupt dubbing alignment. */
        internal fun sourceBody(pieces: IntArray, maxSourceTokens: Int): IntArray {
            require(maxSourceTokens >= 3) { "Invalid source token limit." }
            require(pieces.size <= maxSourceTokens - 3) {
                "Dialogue exceeds the translation model's token limit; refusing a partial translation."
            }
            return pieces
        }

        /** Return only after EOS; malformed logits or an exhausted budget must not look successful. */
        internal fun decodeTokens(budget: Int, nextToken: () -> Int?): List<Int> {
            require(budget > 0) { "Invalid decoder token budget." }
            val generated = ArrayList<Int>(budget)
            repeat(budget) {
                val next = nextToken()
                    ?: error("IndicTrans2 decoder returned invalid or non-finite logits.")
                if (next == IndicTrans2BpeTokenizer.EOS) return generated
                generated.add(next)
            }
            error("IndicTrans2 decoder exhausted its token budget before EOS; refusing partial output.")
        }

        fun normalizeLanguage(tag: String): String = when (tag.trim().lowercase()) {
            "en", "en-us", "en-gb", "eng_latn" -> SOURCE_LANGUAGE
            "hi", "hi-in", "hin_deva" -> TARGET_LANGUAGE
            else -> tag.trim().lowercase()
        }

        suspend fun open(modelDirectory: File, threads: Int = 2): IndicTrans2HindiTranslationEngine =
            withContext(Dispatchers.IO) {
                require(threads in 1..4) { "ONNX Runtime thread count must be between 1 and 4." }
                require(IndicTrans2HindiModelStore().isInstalled(modelDirectory)) {
                    "Offline Hindi translation model is missing or failed SHA-256 verification."
                }
                val files = IndicTrans2HindiModelFiles.fromDirectory(modelDirectory)
                val metadata = JSONObject(files.metadata.readText(Charsets.UTF_8))
                val sourceSize = metadata.getInt("srcVocabSize")
                val targetSize = metadata.getInt("tgtVocabSize")
                val maxTokens = metadata.optInt("maxSourceTokens", 256)
                require(sourceSize > 3 && targetSize > 3 && maxTokens > 3) {
                    "Offline Hindi translation model metadata is invalid."
                }
                val tags = metadata.optJSONObject("langTagIds")
                val sourceTag = tags?.optInt(SOURCE_FLORES_TAG, SOURCE_TAG_ID) ?: SOURCE_TAG_ID
                val targetTag = tags?.optInt(TARGET_FLORES_TAG, TARGET_TAG_ID) ?: TARGET_TAG_ID
                require(sourceTag == SOURCE_TAG_ID && targetTag == TARGET_TAG_ID) {
                    "The installed translation model is not the verified English-to-Hindi family."
                }
                val sourceBpe = IndicTrans2BpeTokenizer.load(files.sourceBpe, sourceSize)
                val targetBpe = IndicTrans2BpeTokenizer.load(files.targetBpe, targetSize)
                val env = OrtEnvironment.getEnvironment()
                val options = OrtSession.SessionOptions()
                var encoder: OrtSession? = null
                var decoder: OrtSession? = null
                try {
                    options.setIntraOpNumThreads(threads)
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    encoder = env.createSession(files.encoder.absolutePath, options)
                    decoder = env.createSession(files.decoder.absolutePath, options)
                    IndicTrans2HindiTranslationEngine(
                        encoder, decoder, sourceBpe, targetBpe, sourceTag, targetTag, maxTokens
                    )
                } catch (failure: Throwable) {
                    runCatching { decoder?.close() }
                    runCatching { encoder?.close() }
                    throw failure
                } finally {
                    options.close()
                }
            }
    }
}

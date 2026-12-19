package com.akki.dubplayer

/** Provider-neutral contract for translating recognized dialogue. */
interface DialogueTranslationEngine {
    val engineId: String
    val mode: DubbingMode
    suspend fun translate(request: DialogueTranslationRequest): DialogueTranslationResponse
}

data class DialogueTranslationInput(val id: String, val text: String) {
    init { require(id.isNotBlank()); require(text.isNotBlank()) }
}

data class DialogueTranslationRequest(
    val sourceLanguageTag: String,
    val targetLanguageTag: String,
    val segments: List<DialogueTranslationInput>
) {
    init {
        require(sourceLanguageTag.isNotBlank())
        require(targetLanguageTag.isNotBlank())
        require(segments.isNotEmpty())
        require(segments.map { it.id }.distinct().size == segments.size) { "Translation segment IDs must be unique" }
    }
}

data class DialogueTranslationResponse(val translations: Map<String, String>)

data class TranslatedDialogue(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val sourceText: String,
    val translatedText: String
)

data class DialogueTranslationResult(
    val dialogue: List<TranslatedDialogue>,
    val translatedCount: Int,
    val totalCount: Int
)

/** Keeps segment identity and movie timestamps unchanged while translating text. */
class DialogueTranslationPipeline {
    suspend fun translate(
        dialogue: List<TranscribedDialogue>,
        engine: DialogueTranslationEngine,
        sourceLanguageTag: String = "en-US",
        targetLanguageTag: String = "hi-IN",
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): DialogueTranslationResult {
        require(dialogue.isNotEmpty()) { "There is no dialogue to translate" }
        require(dialogue.all { it.startMs >= 0L && it.endMs > it.startMs && it.text.isNotBlank() }) {
            "Dialogue contains invalid timing or empty text"
        }
        val inputs = dialogue.mapIndexed { index, segment ->
            DialogueTranslationInput("segment-$index", segment.text)
        }
        val response = engine.translate(
            DialogueTranslationRequest(sourceLanguageTag, targetLanguageTag, inputs)
        )
        val expectedIds = inputs.map { it.id }.toSet()
        require(response.translations.keys == expectedIds) {
            "Translation response must contain exactly one result for every dialogue segment"
        }
        val translated = dialogue.mapIndexed { index, segment ->
            val text = response.translations.getValue("segment-$index").trim()
            require(text.isNotBlank()) { "Translation response contains empty dialogue" }
            onProgress(index + 1, dialogue.size)
            TranslatedDialogue(
                id = "segment-$index",
                startMs = segment.startMs,
                endMs = segment.endMs,
                sourceText = segment.text,
                translatedText = text
            )
        }
        return DialogueTranslationResult(translated, translated.size, dialogue.size)
    }
}
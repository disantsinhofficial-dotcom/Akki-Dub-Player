package com.akki.dubplayer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueTranslationPipelineTest {
    @Test
    fun translatesDialogueWithoutChangingMovieTimestamps() = runBlocking {
        val source = listOf(
            TranscribedDialogue(1_250L, 2_400L, "Good morning."),
            TranscribedDialogue(4_000L, 5_100L, "Let's go.")
        )
        val engine = FakeTranslationEngine { request ->
            request.segments.associate { it.id to "HI: ${it.text}" }
        }
        val progress = mutableListOf<Pair<Int, Int>>()

        val result = DialogueTranslationPipeline().translate(source, engine) { done, total ->
            progress += done to total
        }

        assertEquals(2, result.translatedCount)
        assertEquals(2, result.totalCount)
        assertEquals(1_250L, result.dialogue[0].startMs)
        assertEquals(2_400L, result.dialogue[0].endMs)
        assertEquals("Good morning.", result.dialogue[0].sourceText)
        assertEquals("HI: Good morning.", result.dialogue[0].translatedText)
        assertEquals(listOf(1 to 2, 2 to 2), progress)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncompleteTranslationResponse(): Unit = runBlocking {
        val engine = FakeTranslationEngine { emptyMap() }
        DialogueTranslationPipeline().translate(
            listOf(TranscribedDialogue(0L, 1_000L, "Hello")), engine
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankTranslation(): Unit = runBlocking {
        val engine = FakeTranslationEngine { request ->
            request.segments.associate { it.id to " " }
        }
        DialogueTranslationPipeline().translate(
            listOf(TranscribedDialogue(0L, 1_000L, "Hello")), engine
        )
    }

    @Test
    fun preservesDifferentDialogueSegmentsAsSeparateEntries() = runBlocking {
        val engine = FakeTranslationEngine { request ->
            request.segments.associate { it.id to "Namaste" }
        }
        val result = DialogueTranslationPipeline().translate(
            listOf(
                TranscribedDialogue(0L, 500L, "Hello"),
                TranscribedDialogue(600L, 1_000L, "Hi")
            ), engine
        )
        assertEquals(2, result.dialogue.size)
        assertTrue(result.dialogue[0].id != result.dialogue[1].id)
    }

    private class FakeTranslationEngine(
        private val response: (DialogueTranslationRequest) -> Map<String, String>
    ) : DialogueTranslationEngine {
        override val engineId = "fake-translation"
        override val mode = DubbingMode.OFFLINE
        override suspend fun translate(request: DialogueTranslationRequest) =
            DialogueTranslationResponse(response(request))
    }
}
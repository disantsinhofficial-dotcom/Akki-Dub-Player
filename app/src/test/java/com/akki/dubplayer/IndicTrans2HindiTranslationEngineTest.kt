package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class IndicTrans2BpeTokenizerTest {
    @Test fun mergesByScoreAndUsesGraphIds() {
        val directory = Files.createTempDirectory("akki-bpe").toFile()
        try {
            val file = File(directory, "vocab.tsv")
            file.writeText(listOf(
                "<unk>\t0.0\t3", "▁\t-1.0\t10", "h\t-1.0\t11", "e\t-1.0\t12",
                "l\t-1.0\t13", "p\t-1.0\t14", "▁h\t-5.0\t20", "el\t-2.0\t21",
                "▁hel\t-3.0\t22", "▁help\t-4.0\t23"
            ).joinToString("\n"))
            val tokenizer = IndicTrans2BpeTokenizer.load(file, 24)
            assertEquals(listOf("▁help"), tokenizer.encodeToPieces("help"))
            assertEquals(23, tokenizer.encode("help").single())
        } finally { directory.deleteRecursively() }
    }

    @Test fun unknownGraphPiecesBecomeUnknownTokens() {
        val directory = Files.createTempDirectory("akki-bpe-unknown").toFile()
        try {
            val file = File(directory, "vocab.tsv")
            file.writeText("<unk>\t0.0\t3\n▁\t-1.0\t10\nz\t-1.0\t-1\n")
            val ids = IndicTrans2BpeTokenizer.load(file, 16).encode("z")
            assertEquals(2, ids.size)
            assertEquals(IndicTrans2BpeTokenizer.UNK, ids[1])
        } finally { directory.deleteRecursively() }
    }

    @Test fun decodesWordBoundaryAndSkipsSpecialTokens() {
        val directory = Files.createTempDirectory("akki-bpe-decode").toFile()
        try {
            val file = File(directory, "vocab.tsv")
            file.writeText("<unk>\t0.0\t3\n▁need\t-1.0\t30\n▁help\t-2.0\t31\n")
            val text = IndicTrans2BpeTokenizer.load(file, 32)
                .decode(listOf(IndicTrans2BpeTokenizer.EOS, 30, 31, 1, 0))
            assertEquals("need help", text)
        } finally { directory.deleteRecursively() }
    }

    @Test fun blankInputProducesNoPieces() {
        val directory = Files.createTempDirectory("akki-bpe-empty").toFile()
        try {
            val file = File(directory, "vocab.tsv")
            file.writeText("<unk>\t0.0\t3\n▁\t-1.0\t10\n")
            val tokenizer = IndicTrans2BpeTokenizer.load(file, 16)
            assertTrue(tokenizer.encodeToPieces("").isEmpty())
            assertTrue(tokenizer.encodeToPieces("   ").isEmpty())
        } finally { directory.deleteRecursively() }
    }
}

class IndicTrans2HindiTextProcessorTest {
    @Test fun protectsAndRestoresPhoneNumbers() {
        val prepared = IndicTransText.preprocess("Call 98765-43210 now", "en")
        assertEquals("Call < ID1 > now", prepared.text)
        assertEquals("98765-43210", prepared.placeholders["<ID1>"])
        assertEquals(
            "Call 98765-43210 now",
            IndicTransText.postprocess(prepared.text, "en", prepared.placeholders)
        )
    }

    @Test fun transliteratesGujaratiThroughDevanagariAndBack() {
        val source = "પાણી"
        val devanagari = IndicTransText.transliterate(source, "gu", "hi")
        assertTrue(devanagari.all { it.code in 0x0900..0x097F })
        assertEquals(source, IndicTransText.transliterate(devanagari, "hi", "gu"))
    }

    @Test fun preservesNumberColonInIndicNormalization() {
        assertEquals("५:३० बजे", IndicTransText.IndicNormalizer.normalize("५:३० बजे", "hi"))
    }
}

class IndicTrans2HindiTranslationLanguageTest {
    @Test fun mapsEnglishAndHindiTags() {
        assertEquals("en", IndicTrans2HindiTranslationEngine.normalizeLanguage("en-US"))
        assertEquals("en", IndicTrans2HindiTranslationEngine.normalizeLanguage("eng_Latn"))
        assertEquals("hi", IndicTrans2HindiTranslationEngine.normalizeLanguage("hi-IN"))
        assertEquals("hi", IndicTrans2HindiTranslationEngine.normalizeLanguage("hin_Deva"))
        assertEquals(4, IndicTrans2HindiTranslationEngine.SOURCE_TAG_ID)
        assertEquals(15, IndicTrans2HindiTranslationEngine.TARGET_TAG_ID)
    }

    @Test fun doesNotMapUnsupportedLanguagesToHindi() {
        assertEquals("gu-in", IndicTrans2HindiTranslationEngine.normalizeLanguage("gu-IN"))
    }
}

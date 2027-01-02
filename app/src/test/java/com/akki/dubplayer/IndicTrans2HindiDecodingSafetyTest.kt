package com.akki.dubplayer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class IndicTrans2HindiDecodingSafetyTest {
    @Test fun acceptsSourceWithinModelLimitWithoutChangingTokens() {
        val source = intArrayOf(4, 15, 42)
        assertArrayEquals(source, IndicTrans2HindiTranslationEngine.sourceBody(source, 6))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSourceThatWouldOtherwiseBeSilentlyTruncated() {
        IndicTrans2HindiTranslationEngine.sourceBody(intArrayOf(1, 2, 3, 4), 6)
    }

    @Test fun returnsGeneratedTokensOnlyWhenEosArrives() {
        var index = 0
        val values = listOf(31, 32, IndicTrans2BpeTokenizer.EOS)
        val decoded = IndicTrans2HindiTranslationEngine.decodeTokens(4) { values[index++] }
        assertEquals(listOf(31, 32), decoded)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsDecoderBudgetExhaustionWithoutEos() {
        var token = 10
        IndicTrans2HindiTranslationEngine.decodeTokens(2) { token++ }
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsInvalidDecoderLogits() {
        IndicTrans2HindiTranslationEngine.decodeTokens(2) { null }
    }
}

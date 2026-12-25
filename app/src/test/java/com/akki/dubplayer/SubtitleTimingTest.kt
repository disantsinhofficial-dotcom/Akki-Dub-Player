package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTimingTest {
    @Test fun shiftsSrtCueBoundariesAndPreservesDialogueText() {
        val input = "1\n00:00:01,000 --> 00:00:02,500\nHello there!\n"
        val expected = "1\n00:00:02,250 --> 00:00:03,750\nHello there!\n"
        assertEquals(expected, SubtitleTiming.shiftText(input, 1250))
    }

    @Test fun shiftsWebVttTimestampsAndKeepsHeader() {
        val input = "WEBVTT\n\n00:01.000 --> 00:02.000\nHello\n"
        val expected = "WEBVTT\n\n00:02.000 --> 00:03.000\nHello\n"
        assertEquals(expected, SubtitleTiming.shiftText(input, 1000))
    }

    @Test fun negativeOffsetClampsCueTimesAtZero() {
        val input = "00:00:00,200 --> 00:00:01,000\nText"
        val expected = "00:00:00,000 --> 00:00:00,500\nText"
        assertEquals(expected, SubtitleTiming.shiftText(input, -500))
    }

    @Test fun zeroOffsetLeavesContentUnchanged() {
        val input = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nText"
        assertEquals(input, SubtitleTiming.shiftText(input, 0))
    }
}

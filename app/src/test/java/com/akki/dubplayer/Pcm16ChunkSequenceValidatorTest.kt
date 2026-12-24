package com.akki.dubplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class Pcm16ChunkSequenceValidatorTest {
    @Test fun acceptsContiguousChunksAndTracksTotalFrames() {
        val validator = Pcm16ChunkSequenceValidator(48_000, 2, maxChunkFrames = 4)
        validator.accept(Pcm16AudioChunk(0, ShortArray(8), 48_000, 2))
        validator.accept(Pcm16AudioChunk(4, ShortArray(4), 48_000, 2))
        assertEquals(6L, validator.framesAccepted)
    }

    @Test fun rejectsGapOrOverlapBetweenChunks() {
        val validator = Pcm16ChunkSequenceValidator(48_000, 1)
        validator.accept(Pcm16AudioChunk(0, shortArrayOf(1, 2), 48_000, 1))
        assertThrows(IOException::class.java) {
            validator.accept(Pcm16AudioChunk(3, shortArrayOf(3), 48_000, 1))
        }
    }

    @Test fun rejectsFormatChange() {
        val validator = Pcm16ChunkSequenceValidator(48_000, 1)
        assertThrows(IOException::class.java) {
            validator.accept(Pcm16AudioChunk(0, shortArrayOf(1, 2), 44_100, 1))
        }
    }

    @Test fun rejectsOversizedChunk() {
        val validator = Pcm16ChunkSequenceValidator(48_000, 1, maxChunkFrames = 2)
        assertThrows(IOException::class.java) {
            validator.accept(Pcm16AudioChunk(0, shortArrayOf(1, 2, 3), 48_000, 1))
        }
    }
}

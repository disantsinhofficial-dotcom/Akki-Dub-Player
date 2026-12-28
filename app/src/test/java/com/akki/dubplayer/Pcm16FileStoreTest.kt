package com.akki.dubplayer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.io.path.createTempDirectory
import java.io.File

class Pcm16FileStoreTest {
    @Test fun cleanupAttemptsEveryStoreInReverseOrderWhenOneDeleteFails() {
        val attempted = mutableListOf<Int>()

        deleteTemporaryPcmStores(listOf(1, 2, 3)) { value ->
            attempted += value
            if (value == 2) throw java.io.IOException("simulated delete failure")
        }

        assertEquals(listOf(3, 2, 1), attempted)
    }

    @Test fun cleanupHandlesEmptyStoreList() {
        val attempted = mutableListOf<Int>()

        deleteTemporaryPcmStores(emptyList<Int>()) { attempted += it }

        assertEquals(emptyList<Int>(), attempted)
    }

    @Test fun appendsAndReadsBoundedFrameWindows() {
        val directory = createTempDirectory().toFile()
        val store = Pcm16FileStore.create(directory, 48_000, 2)
        try {
            store.append(shortArrayOf(1, 2, 3, 4))
            store.append(shortArrayOf(5, 6, 7, 8))
            assertEquals(4L, store.frameCount)
            assertArrayEquals(shortArrayOf(3, 4, 5, 6), store.readFrames(1, 2))
        } finally {
            store.delete()
            directory.deleteRecursively()
        }
    }

    @Test fun rejectsPartialFramesAndOutOfRangeReads() {
        val directory = createTempDirectory().toFile()
        val store = Pcm16FileStore.create(directory, 16_000, 2)
        try {
            assertThrows(IllegalArgumentException::class.java) { store.append(shortArrayOf(1)) }
            store.append(shortArrayOf(1, 2))
            assertThrows(IllegalArgumentException::class.java) { store.readFrames(1, 1) }
        } finally {
            store.delete()
            directory.deleteRecursively()
        }
    }

    @Test fun deleteClosesAndRemovesBackingFile() {
        val directory = createTempDirectory().toFile()
        val store = Pcm16FileStore.create(directory, 16_000, 1)
        val file: File = store.file
        store.append(shortArrayOf(42))
        store.delete()
        assertFalse(file.exists())
        directory.deleteRecursively()
    }
}

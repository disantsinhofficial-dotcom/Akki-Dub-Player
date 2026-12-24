package com.akki.dubplayer

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Random-access, file-backed interleaved PCM16 storage.
 *
 * Appends and reads are frame-aligned; readFrames allocates only the requested
 * window, allowing render stages to keep memory bounded. Closing releases the
 * file handle but deliberately preserves the file; delete() removes it.
 */
class Pcm16FileStore private constructor(
    val file: File,
    val sampleRateHz: Int,
    val channelCount: Int
) : Closeable {
    private val handle = RandomAccessFile(file, "rw")
    private var closed = false
    var frameCount: Long = 0L
        private set

    init {
        require(sampleRateHz in 1..192_000) { "PCM sample rate is outside the supported range." }
        require(channelCount in 1..2) { "PCM must be mono or stereo." }
        require(file.isFile) { "PCM backing file could not be created." }
    }

    @Synchronized
    fun append(samples: ShortArray) {
        checkOpen()
        require(samples.isNotEmpty() && samples.size % channelCount == 0) {
            "Appended PCM must contain complete non-empty frames."
        }
        val bytes = Math.multiplyExact(samples.size, 2)
        val buffer = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(buffer::putShort)
        handle.seek(Math.multiplyExact(frameCount, channelCount.toLong() * 2L))
        handle.write(buffer.array())
        frameCount = Math.addExact(frameCount, (samples.size / channelCount).toLong())
    }

    @Synchronized
    fun readFrames(startFrame: Long, requestedFrames: Int): ShortArray {
        checkOpen()
        require(startFrame >= 0L && requestedFrames > 0) { "PCM read window must be positive." }
        require(startFrame <= frameCount && requestedFrames.toLong() <= frameCount - startFrame) {
            "PCM read window is outside the stored timeline."
        }
        val sampleCount = Math.multiplyExact(requestedFrames, channelCount)
        val bytes = ByteArray(Math.multiplyExact(sampleCount, 2))
        handle.seek(Math.multiplyExact(startFrame, channelCount.toLong() * 2L))
        handle.readFully(bytes)
        val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(sampleCount).also(input::get)
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            handle.close()
        }
    }

    @Synchronized
    fun delete() {
        close()
        if (file.exists() && !file.delete()) {
            throw IOException("Could not delete temporary PCM file: ${file.name}")
        }
    }

    private fun checkOpen() {
        check(!closed) { "PCM file store is closed." }
    }

    companion object {
        fun create(cacheDirectory: File, sampleRateHz: Int, channelCount: Int): Pcm16FileStore {
            require(sampleRateHz in 1..192_000)
            require(channelCount in 1..2)
            if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) {
                throw IOException("Could not create PCM cache directory.")
            }
            val file = File.createTempFile("akki-pcm-", ".s16le", cacheDirectory)
            return try {
                Pcm16FileStore(file, sampleRateHz, channelCount)
            } catch (error: Throwable) {
                file.delete()
                throw error
            }
        }
    }
}

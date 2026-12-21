package com.akki.dubplayer

import java.io.OutputStream

/**
 * Writes mixed signed PCM16 samples as a standard little-endian RIFF/WAVE stream.
 * The caller owns the output stream; this writer does not close it.
 */
object Pcm16WavWriter {
    fun write(mix: Pcm16MixResult, output: OutputStream) {
        require(mix.sampleRateHz in 8_000..192_000) { "Unsupported WAV sample rate" }
        require(mix.channelCount in 1..2) { "WAV output must be mono or stereo" }
        require(mix.samples.isNotEmpty() && mix.samples.size % mix.channelCount == 0) {
            "WAV PCM must contain complete non-empty frames"
        }

        val dataSize = Math.multiplyExact(mix.samples.size.toLong(), 2L)
        val riffSize = Math.addExact(36L, dataSize)
        require(riffSize <= 0xFFFF_FFFFL) { "PCM is too large for a standard RIFF/WAVE file" }

        val blockAlign = mix.channelCount * 2
        val byteRate = Math.multiplyExact(mix.sampleRateHz, blockAlign)

        output.writeAscii("RIFF")
        output.writeLe32(riffSize)
        output.writeAscii("WAVE")
        output.writeAscii("fmt ")
        output.writeLe32(16)
        output.writeLe16(1)
        output.writeLe16(mix.channelCount)
        output.writeLe32(mix.sampleRateHz.toLong())
        output.writeLe32(byteRate.toLong())
        output.writeLe16(blockAlign)
        output.writeLe16(16)
        output.writeAscii("data")
        output.writeLe32(dataSize)
        mix.samples.forEach { sample -> output.writeLe16(sample.toInt()) }
    }

    private fun OutputStream.writeAscii(value: String) {
        value.forEach { write(it.code) }
    }

    private fun OutputStream.writeLe16(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
    }

    private fun OutputStream.writeLe32(value: Long) {
        write((value and 0xFF).toInt())
        write(((value ushr 8) and 0xFF).toInt())
        write(((value ushr 16) and 0xFF).toInt())
        write(((value ushr 24) and 0xFF).toInt())
    }
}

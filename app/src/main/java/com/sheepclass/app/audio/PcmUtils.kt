package com.sheepclass.app.audio

object PcmUtils {
    const val SAMPLE_RATE = 16_000
    const val FRAME_SAMPLES = 512
    const val FRAME_BYTES = FRAME_SAMPLES * 2 // 1024 bytes (16-bit mono)
    const val FRAME_DURATION_MS = 32
    const val BYTES_PER_SECOND = SAMPLE_RATE * 2 // 32,000 bytes/sec

    fun shortArrayToLittleEndianBytes(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    fun encodePcm16MonoToWav(
        pcmBytes: ByteArray,
        sampleRate: Int = SAMPLE_RATE
    ): ByteArray {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = pcmBytes.size
        val riffChunkSize = 36 + dataSize

        val out = ByteArray(44 + dataSize)
        // "RIFF"
        out[0] = 'R'.code.toByte()
        out[1] = 'I'.code.toByte()
        out[2] = 'F'.code.toByte()
        out[3] = 'F'.code.toByte()
        writeIntLE(out, 4, riffChunkSize)
        // "WAVE"
        out[8] = 'W'.code.toByte()
        out[9] = 'A'.code.toByte()
        out[10] = 'V'.code.toByte()
        out[11] = 'E'.code.toByte()
        // "fmt "
        out[12] = 'f'.code.toByte()
        out[13] = 'm'.code.toByte()
        out[14] = 't'.code.toByte()
        out[15] = ' '.code.toByte()
        writeIntLE(out, 16, 16) // PCM subchunk size
        writeShortLE(out, 20, 1) // AudioFormat = 1 (PCM)
        writeShortLE(out, 22, channels)
        writeIntLE(out, 24, sampleRate)
        writeIntLE(out, 28, byteRate)
        writeShortLE(out, 32, blockAlign)
        writeShortLE(out, 34, bitsPerSample)
        // "data"
        out[36] = 'd'.code.toByte()
        out[37] = 'a'.code.toByte()
        out[38] = 't'.code.toByte()
        out[39] = 'a'.code.toByte()
        writeIntLE(out, 40, dataSize)
        if (dataSize > 0) {
            System.arraycopy(pcmBytes, 0, out, 44, dataSize)
        }
        return out
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }
}

/**
 * Accumulates 32ms (512-sample) PCM frames into 32ms (1-frame) packets by default
 * for ultra-low-latency WebSocket + Gzip transmission while supporting instant flush on speech boundaries.
 */
class PcmPacketAccumulator(
    private val targetFramesPerPacket: Int = 1
) {
    private val buffer = ArrayList<ShortArray>(targetFramesPerPacket)

    @Synchronized
    fun append(frame: ShortArray): ByteArray? {
        buffer.add(frame)
        if (buffer.size >= targetFramesPerPacket) {
            return drainInternal()
        }
        return null
    }

    @Synchronized
    fun flush(): ByteArray? {
        if (buffer.isEmpty()) return null
        return drainInternal()
    }

    @Synchronized
    fun reset() {
        buffer.clear()
    }

    private fun drainInternal(): ByteArray {
        var totalSamples = 0
        for (frame in buffer) {
            totalSamples += frame.size
        }
        val out = ByteArray(totalSamples * 2)
        var offset = 0
        for (frame in buffer) {
            for (s in frame) {
                val value = s.toInt()
                out[offset++] = (value and 0xFF).toByte()
                out[offset++] = ((value ushr 8) and 0xFF).toByte()
            }
        }
        buffer.clear()
        return out
    }
}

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
}

/**
 * Accumulates 32ms (512-sample) PCM frames into ~128ms (4-frame) packets
 * for efficient WebSocket + Gzip transmission while supporting instant flush on speech end.
 */
class PcmPacketAccumulator(
    private val targetFramesPerPacket: Int = 4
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

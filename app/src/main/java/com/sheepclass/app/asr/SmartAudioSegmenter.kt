package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import kotlin.math.sqrt

data class AudioSegment(
    val seq: Long,
    val pcmBytes: ByteArray,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationMs: Long
)

/**
 * Adaptive VAD-driven audio segmenter for HTTP/segment-based ASR engines.
 * - Drops short noise bursts (< minSegmentMs) on normal speech end.
 * - Emits immediately on natural speech pauses (>= minSegmentMs).
 * - Soft-cuts continuous speech between softMaxMs and hardMaxMs at local RMS valleys,
 *   retaining overlapFrames (320ms) into the next segment so words are never clipped.
 */
class SmartAudioSegmenter(
    private val minSegmentMs: Long = DEFAULT_MIN_SEGMENT_MS,
    private val softMaxMs: Long = DEFAULT_SOFT_MAX_MS,
    private val hardMaxMs: Long = DEFAULT_HARD_MAX_MS,
    private val overlapFrames: Int = DEFAULT_OVERLAP_FRAMES,
    private val valleyRmsThreshold: Double = DEFAULT_VALLEY_RMS_THRESHOLD
) {
    private val activeFrames = ArrayList<ShortArray>()
    private var seqCounter = 0L
    private var segmentStartMs = 0L

    @Synchronized
    fun onVadFrames(
        vadResult: VadGateResult,
        boostedFrames: List<ShortArray>,
        currentElapsedMs: Long
    ): List<AudioSegment> {
        val emitted = ArrayList<AudioSegment>(1)

        if (boostedFrames.isNotEmpty()) {
            if (activeFrames.isEmpty()) {
                val preRollMs = boostedFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
                segmentStartMs = (currentElapsedMs - preRollMs).coerceAtLeast(0L)
            }
            for (frame in boostedFrames) {
                activeFrames.add(frame.copyOf())
                val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
                if (durationMs >= hardMaxMs || (durationMs >= softMaxMs && computeRms(frame) <= valleyRmsThreshold)) {
                    emitted.add(emitCurrentSegmentLocked(currentElapsedMs, keepOverlap = true))
                }
            }
        }

        if (vadResult.speechJustEnded && activeFrames.isNotEmpty()) {
            val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
            if (durationMs >= minSegmentMs) {
                emitted.add(emitCurrentSegmentLocked(currentElapsedMs, keepOverlap = false))
            } else {
                activeFrames.clear()
            }
        }

        return emitted
    }

    @Synchronized
    fun currentDurationMs(): Long {
        return activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
    }

    @Synchronized
    fun snapshotCurrentPcmBytes(): ByteArray? {
        if (activeFrames.isEmpty()) return null
        val totalSamples = activeFrames.sumOf { it.size }
        val pcmBytes = ByteArray(totalSamples * 2)
        var offset = 0
        for (frame in activeFrames) {
            for (s in frame) {
                val v = s.toInt()
                pcmBytes[offset++] = (v and 0xFF).toByte()
                pcmBytes[offset++] = ((v ushr 8) and 0xFF).toByte()
            }
        }
        return pcmBytes
    }

    @Synchronized
    fun flush(currentElapsedMs: Long): AudioSegment? {
        if (activeFrames.isEmpty()) return null
        val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
        if (durationMs < MIN_FLUSH_MS) {
            activeFrames.clear()
            return null
        }
        return emitCurrentSegmentLocked(currentElapsedMs, keepOverlap = false)
    }

    @Synchronized
    fun reset() {
        activeFrames.clear()
        seqCounter = 0L
        segmentStartMs = 0L
    }

    private fun emitCurrentSegmentLocked(
        currentElapsedMs: Long,
        keepOverlap: Boolean
    ): AudioSegment {
        val seq = ++seqCounter
        val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
        val endMs = maxOf(segmentStartMs + durationMs, currentElapsedMs)

        val totalSamples = activeFrames.sumOf { it.size }
        val pcmBytes = ByteArray(totalSamples * 2)
        var offset = 0
        for (frame in activeFrames) {
            for (s in frame) {
                val v = s.toInt()
                pcmBytes[offset++] = (v and 0xFF).toByte()
                pcmBytes[offset++] = ((v ushr 8) and 0xFF).toByte()
            }
        }

        val overlapTail = if (keepOverlap && overlapFrames > 0) {
            activeFrames.takeLast(minOf(overlapFrames, activeFrames.size)).map { it.copyOf() }
        } else {
            emptyList()
        }

        val emittedSegment = AudioSegment(
            seq = seq,
            pcmBytes = pcmBytes,
            startTimeMs = segmentStartMs,
            endTimeMs = endMs,
            durationMs = durationMs
        )

        activeFrames.clear()
        if (overlapTail.isNotEmpty()) {
            activeFrames.addAll(overlapTail)
            val overlapMs = overlapTail.size.toLong() * PcmUtils.FRAME_DURATION_MS
            segmentStartMs = (endMs - overlapMs).coerceAtLeast(0L)
        } else {
            segmentStartMs = endMs
        }

        return emittedSegment
    }

    private fun computeRms(frame: ShortArray): Double {
        if (frame.isEmpty()) return 0.0
        var sum = 0.0
        for (s in frame) {
            val d = s.toDouble()
            sum += d * d
        }
        return sqrt(sum / frame.size)
    }

    companion object {
        const val DEFAULT_MIN_SEGMENT_MS = 800L
        const val DEFAULT_SOFT_MAX_MS = 10_000L
        const val DEFAULT_HARD_MAX_MS = 12_000L
        const val DEFAULT_OVERLAP_FRAMES = 10 // 320ms
        const val DEFAULT_VALLEY_RMS_THRESHOLD = 450.0
        private const val MIN_FLUSH_MS = 256L
    }
}

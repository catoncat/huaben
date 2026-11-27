package com.luna.storynote.audio

import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Pure-Kotlin PCM resampling & perceptual loudness helpers for microphone capture and UI metering.
 */
object PcmResampler {
    const val NOISE_FLOOR_RMS: Float = 0.004f
    private const val MIN_DBFS: Double = -48.0
    private const val MAX_DBFS: Double = -8.0

    /**
     * Linearly resamples mono 16-bit little-endian PCM from [srcSampleRate] to [dstSampleRate].
     * When sample rates match, returns [src] directly (zero-copy) if [length] == [src].size,
     * otherwise returns a trimmed copy of [length] bytes.
     */
    fun resampleMono16(
        src: ByteArray,
        length: Int,
        srcSampleRate: Int,
        dstSampleRate: Int = FrontierProtocol.SAMPLE_RATE,
    ): ByteArray {
        val safeLen = length.coerceIn(0, src.size) and 1.inv()
        if (safeLen <= 0 || srcSampleRate <= 0 || dstSampleRate <= 0) return ByteArray(0)
        if (srcSampleRate == dstSampleRate) {
            return if (safeLen == src.size) src else src.copyOf(safeLen)
        }

        val srcSamples = safeLen / 2
        val dstSamples = ((srcSamples.toDouble() * dstSampleRate.toDouble()) / srcSampleRate.toDouble())
            .roundToInt()
            .coerceAtLeast(0)
        if (dstSamples <= 0) return ByteArray(0)

        val out = ByteArray(dstSamples * 2)
        val ratio = srcSampleRate.toDouble() / dstSampleRate.toDouble()
        val lastSrcIndex = srcSamples - 1

        for (j in 0 until dstSamples) {
            val pos = j * ratio
            val idx0 = pos.toInt().coerceIn(0, lastSrcIndex)
            val idx1 = (idx0 + 1).coerceAtMost(lastSrcIndex)
            val frac = pos - idx0

            val s0 = readSample(src, idx0)
            val s1 = readSample(src, idx1)
            val sample = (s0 + (s1 - s0) * frac)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

            val outOff = j * 2
            out[outOff] = (sample and 0xFF).toByte()
            out[outOff + 1] = ((sample ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Maps normalized linear RMS (0..1) to a perceptual 0..1 visual meter level using dBFS scaling.
     * - Below noise floor (~ -48 dBFS, rms < 0.004f): 0f
     * - Normal child speech (-30..-10 dBFS): ~0.45f..0.95f
     * - Loud speech (>= -8 dBFS): 1.0f
     */
    fun rmsToVisualLevel(rms: Float): Float {
        if (!rms.isFinite() || rms < NOISE_FLOOR_RMS) return 0f
        val db = 20.0 * log10(rms.toDouble().coerceAtMost(1.0))
        if (db <= MIN_DBFS) return 0f
        return ((db - MIN_DBFS) / (MAX_DBFS - MIN_DBFS)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Fast-attack, smooth-decay envelope follower that cleanly snaps to 0f on silence.
     */
    fun smoothVoiceEnergy(current: Float, target: Float): Float {
        val cur = if (current.isFinite()) current.coerceIn(0f, 1f) else 0f
        val dst = if (target.isFinite()) target.coerceIn(0f, 1f) else 0f
        return if (dst > cur) {
            (cur + (dst - cur) * 0.68f).coerceIn(0f, 1f)
        } else {
            val decayed = cur * 0.72f + dst * 0.28f
            if (dst <= 0f && decayed < 0.02f) 0f else decayed.coerceIn(0f, 1f)
        }
    }

    private fun readSample(pcm: ByteArray, sampleIndex: Int): Int {
        val off = sampleIndex * 2
        val lo = pcm[off].toInt() and 0xFF
        val hi = pcm[off + 1].toInt()
        return (hi shl 8) or lo
    }
}

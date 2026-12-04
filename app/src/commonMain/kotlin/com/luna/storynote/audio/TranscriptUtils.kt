package com.luna.storynote.audio

import kotlin.math.abs
import kotlin.math.roundToInt

object TranscriptUtils {
    val PUNCT_CHARS = setOf('。', '，', '！', '？', ',', '.', '!', '?', '；', '：')

    fun joinTranscriptText(left: String, right: String): String {
        val a = left.trim()
        val b = right.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val lastA = a.last()
        val firstB = b.first()
        val asciiWord = lastA.code < 128 && lastA.isLetterOrDigit() && firstB.code < 128 && firstB.isLetterOrDigit()
        return if (asciiWord) "$a $b" else "$a$b"
    }

    fun hasSpeechChars(text: String): Boolean = text.any { it.isLetterOrDigit() }

    /**
     * Counts spoken syllable-like units for duration/plausibility math:
     * each CJK character counts as 1 unit; each ASCII word counts as 2 units (short) or length/2.5.
     */
    fun spokenUnitCount(text: String): Int {
        var units = 0
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val code = ch.code
            when {
                (code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF) -> {
                    units += 1
                    i++
                }
                ch.isLetter() && code < 128 -> {
                    val start = i
                    while (i < text.length && text[i].isLetter() && text[i].code < 128) i++
                    val len = i - start
                    units += ((len + 2) / 3).coerceIn(1, 4)
                }
                ch.isDigit() -> {
                    units += 1
                    i++
                }
                else -> i++
            }
        }
        return units.coerceAtLeast(1)
    }

    fun framePeak(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset): Int {
        val end = (offset + length).coerceAtMost(pcm.size)
        var peak = 0
        var i = offset
        while (i + 1 < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val a = if (sample == Int.MIN_VALUE) Int.MAX_VALUE else abs(sample)
            if (a > peak) peak = a
            i += 2
        }
        return peak
    }

    fun isFrameSilent(frame: ByteArray, peakThreshold: Int = 180): Boolean =
        framePeak(frame) < peakThreshold

    /**
     * Trims long leading/trailing pauses down to a natural 180ms pre-roll and 220ms tail using
     * noise-floor-adaptive thresholding so soft voices on tablets are never mistaken for silence.
     *
     * Safety invariant: if ASR recognized text from [pcm], this function NEVER discards [pcm]
     * down to a tiny stub shorter than [expectedMinMs].
     */
    fun trimSilenceEdges(pcm: ByteArray, expectedMinMs: Long = 0L): ByteArray {
        val frameBytes = FrontierProtocol.PCM_FRAME_BYTES // 20ms = 640 bytes
        val frameCount = pcm.size / frameBytes
        if (frameCount <= 20) return pcm

        val peaks = IntArray(frameCount) { idx -> framePeak(pcm, idx * frameBytes, frameBytes) }
        val sortedPeaks = peaks.copyOf().apply { sort() }
        val noiseFloor = sortedPeaks[(frameCount * 15) / 100].coerceIn(20, 350)
        val startThreshold = maxOf((noiseFloor * 2.2).toInt(), 90)
        val endThreshold = maxOf((noiseFloor * 1.9).toInt(), 80)

        val firstSpeechFrame = peaks.indexOfFirst { it >= startThreshold }
        if (firstSpeechFrame < 0) {
            // ASR heard real words even though amplitude was quiet — keep the recording intact!
            return pcm
        }
        val lastSpeechFrame = (frameCount - 1 downTo firstSpeechFrame).firstOrNull { peaks[it] >= endThreshold }
            ?: firstSpeechFrame

        val preRollFrames = 9   // 180ms breath pre-roll
        val postRollFrames = 11 // 220ms natural tail
        val startFrame = (firstSpeechFrame - preRollFrames).coerceAtLeast(0)
        val endFrame = (lastSpeechFrame + 1 + postRollFrames).coerceAtMost(frameCount)
        val trimmedDurMs = (endFrame - startFrame) * 20L
        val rawDurMs = frameCount * 20L

        // Guard against a single loud transient/click chopping off quiet surrounding speech.
        if (expectedMinMs > 0L && trimmedDurMs < expectedMinMs && rawDurMs > trimmedDurMs) {
            val needFrames = ((expectedMinMs + 19L) / 20L).toInt().coerceAtMost(frameCount)
            val expandedStart = (endFrame - needFrames).coerceAtLeast(0)
            val expandedEnd = (expandedStart + needFrames).coerceAtMost(frameCount)
            return pcm.copyOfRange(expandedStart * frameBytes, expandedEnd * frameBytes)
        }

        val startByte = startFrame * frameBytes
        val endByte = (endFrame * frameBytes).coerceAtMost(pcm.size)
        return if (endByte > startByte) pcm.copyOfRange(startByte, endByte) else pcm
    }

    /**
     * Gently boosts quiet-but-clear recordings (e.g. child sitting slightly away from a tablet mic)
     * up to comfortable playback loudness without amplifying pure noise floor.
     */
    fun normalizeQuietSpeech(pcm: ByteArray, knownNoiseFloor: Int? = null): ByteArray {
        val frameBytes = FrontierProtocol.PCM_FRAME_BYTES
        val frameCount = pcm.size / frameBytes
        if (frameCount < 4) return pcm
        val peaks = IntArray(frameCount) { idx -> framePeak(pcm, idx * frameBytes, frameBytes) }
        val maxPeak = peaks.maxOrNull() ?: return pcm
        if (maxPeak !in 140..5500) return pcm
        val noiseFloor = knownNoiseFloor?.coerceAtLeast(20) ?: run {
            val sorted = peaks.copyOf().apply { sort() }
            sorted[(frameCount * 3) / 100].coerceAtLeast(20)
        }
        if (maxPeak < (noiseFloor * 1.55).toInt()) return pcm

        val gain = (14_000.0 / maxPeak.toDouble()).coerceIn(1.0, 6.0)
        if (gain <= 1.15) return pcm
        val out = ByteArray(pcm.size)
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val boosted = (sample * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = (boosted and 0xFF).toByte()
            out[i + 1] = ((boosted ushr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    /**
     * Detects natural breath pauses (>= 100ms low-energy valleys surrounded by speech) in 16kHz PCM
     * and returns their midpoint offsets in milliseconds for accurate clause-span snapping.
     */
    fun detectPauseOffsetsMs(pcm: ByteArray): List<Long> {
        val frameBytes = FrontierProtocol.PCM_FRAME_BYTES
        val frameCount = pcm.size / frameBytes
        if (frameCount < 15) return emptyList()
        val peaks = IntArray(frameCount) { idx -> framePeak(pcm, idx * frameBytes, frameBytes) }
        val sorted = peaks.copyOf().apply { sort() }
        val noiseFloor = sorted[(frameCount * 15) / 100].coerceIn(20, 400)
        val maxPeak = sorted.last().coerceAtLeast(1)
        val valleyThreshold = maxOf((noiseFloor * 1.9).toInt(), (maxPeak * 0.14).toInt(), 90)
            .coerceAtMost((maxPeak * 0.55).toInt().coerceAtLeast(90))

        val pauses = mutableListOf<Long>()
        var seenSpeech = false
        var quietStart = -1
        for (i in 0 until frameCount) {
            val isQuiet = peaks[i] < valleyThreshold
            if (!isQuiet) {
                if (seenSpeech && quietStart >= 0 && (i - quietStart) >= 5) {
                    val midFrame = (quietStart + i) / 2
                    pauses.add(midFrame * 20L)
                }
                seenSpeech = true
                quietStart = -1
            } else if (seenSpeech && quietStart < 0) {
                quietStart = i
            }
        }
        return pauses
    }

    /**
     * Splits a continuous PCM window proportionally across a batch of simultaneously finalized
     * utterances (snapping cut points to detected low-energy pauses) so no utterance ever receives
     * an empty audio slice.
     */
    fun splitPcmForUtteranceBatch(windowPcm: ByteArray, texts: List<String>): List<ByteArray> {
        if (texts.isEmpty()) return emptyList()
        if (texts.size == 1) return listOf(windowPcm)
        val totalSamples = windowPcm.size / 2
        if (totalSamples <= 0) return List(texts.size) { ByteArray(0) }

        val weights = texts.map { spokenUnitCount(it) }
        val totalWeight = weights.sum().coerceAtLeast(1)
        val totalMs = (totalSamples * 1000L) / FrontierProtocol.SAMPLE_RATE
        val pauses = detectPauseOffsetsMs(windowPcm)

        val cutBytes = IntArray(texts.size + 1)
        cutBytes[0] = 0
        cutBytes[texts.size] = totalSamples * 2

        var accWeight = 0
        for (i in 0 until texts.size - 1) {
            accWeight += weights[i]
            val propMs = (totalMs * accWeight) / totalWeight
            val prevMs = (cutBytes[i].toLong() / 2L) * 1000L / FrontierProtocol.SAMPLE_RATE
            val spanMs = (totalMs * weights[i]) / totalWeight
            val snapWindow = (spanMs * 0.35).toLong().coerceAtLeast(120L)
            val snappedMs = pauses
                .filter { p -> p > prevMs + 100L && p < totalMs - 100L && abs(p - propMs) <= snapWindow }
                .minByOrNull { abs(it - propMs) }
                ?: propMs
            val samplePos = ((snappedMs * FrontierProtocol.SAMPLE_RATE) / 1000L)
                .toInt()
                .coerceIn(cutBytes[i] / 2, totalSamples)
            cutBytes[i + 1] = samplePos * 2
        }

        return List(texts.size) { idx ->
            val s = cutBytes[idx]
            val e = cutBytes[idx + 1]
            if (e > s) windowPcm.copyOfRange(s, e) else ByteArray(0)
        }
    }

    /**
     * Detects when streaming ASR silently resets its rolling window on the same utterance index
     * (e.g., Doubao Frontier resetting a ~40s monologue from 114 chars back to 2 fresh chars
     * without emitting `is_vad_finished=true`), so the recorder commits `previousDraft` instead
     * of overwriting and losing it.
     */
    fun isLikelyServerWindowReset(previousDraft: String, nextDraft: String): Boolean {
        val prev = previousDraft.trim()
        val next = nextDraft.trim()
        if (prev.isEmpty() || next.isEmpty()) return false
        if (spokenUnitCount(prev) < 6) return false
        val sharpShrink = next.length <= (prev.length * 0.45).toInt() || (prev.length - next.length) >= 14
        if (!sharpShrink) return false

        val prevNorm = prev.filter { it !in PUNCT_CHARS && !it.isWhitespace() }.lowercase()
        val nextNorm = next.filter { it !in PUNCT_CHARS && !it.isWhitespace() }.lowercase()
        if (prevNorm.isEmpty() || nextNorm.isEmpty()) return false
        var commonPrefix = 0
        val maxCheck = minOf(prevNorm.length, nextNorm.length)
        while (commonPrefix < maxCheck && prevNorm[commonPrefix] == nextNorm[commonPrefix]) {
            commonPrefix++
        }
        return commonPrefix < 3
    }
}

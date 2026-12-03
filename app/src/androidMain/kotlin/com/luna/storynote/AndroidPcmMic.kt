package com.luna.storynote

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.luna.storynote.audio.FrontierProtocol
import com.luna.storynote.audio.PcmResampler
import java.util.concurrent.atomic.AtomicBoolean

internal class AndroidPcmMic(
    private val appContext: Context,
) : PlatformPcmMic {
    private data class CaptureProfile(val audioSource: Int, val sampleRate: Int, val label: String)
    private data class OpenedCandidate(val record: AudioRecord, val profile: CaptureProfile, val index: Int, val chunkBytes: Int)

    private companion object {
        private const val TAG = "StoryNoteMic"
    }

    // 48k 优先：部分华为/鸿蒙设备的 16k 输入通道增益极低（峰值仅满幅 1%~2%），
    // 语音识别会把它当静音；同一台设备 48k 通道正常，再重采样到 16k 送识别。
    private val candidates = listOf(
        CaptureProfile(MediaRecorder.AudioSource.VOICE_RECOGNITION, 48000, "VOICE_RECOGNITION@48k"),
        CaptureProfile(MediaRecorder.AudioSource.MIC, 48000, "MIC@48k"),
        CaptureProfile(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 48000, "VOICE_COMMUNICATION@48k"),
        CaptureProfile(MediaRecorder.AudioSource.DEFAULT, 48000, "DEFAULT@48k"),
        CaptureProfile(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, "VOICE_RECOGNITION@16k"),
        CaptureProfile(MediaRecorder.AudioSource.MIC, 16000, "MIC@16k"),
        CaptureProfile(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, "VOICE_COMMUNICATION@16k"),
        CaptureProfile(MediaRecorder.AudioSource.DEFAULT, 16000, "DEFAULT@16k"),
        CaptureProfile(MediaRecorder.AudioSource.VOICE_RECOGNITION, 44100, "VOICE_RECOGNITION@44.1k"),
        CaptureProfile(MediaRecorder.AudioSource.MIC, 44100, "MIC@44.1k"),
    )

    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val stateLock = Any()
    private var activeRecord: AudioRecord? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var running = false
    private var thread: Thread? = null

    override fun start(onPcmChunk: (bytes: ByteArray, length: Int) -> Unit) = start(onPcmChunk) {}

    @SuppressLint("MissingPermission")
    override fun start(
        onPcmChunk: (bytes: ByteArray, length: Int) -> Unit,
        onError: (String) -> Unit,
    ) {
        stop()
        requestAudioFocus()
        val lastErr = StringBuilder()
        val initial: OpenedCandidate = openNextCandidate(0, lastErr) ?: run {
            abandonAudioFocus()
            val detail = lastErr.toString().ifBlank { "无法初始化录音器" }
            throw IllegalStateException("麦克风采集失败（$detail），请检查是否被其他应用占用")
        }

        running = true
        synchronized(stateLock) { activeRecord = initial.record }
        val errorReported = AtomicBoolean(false)
        fun reportError(msg: String) {
            if (errorReported.compareAndSet(false, true)) onError(msg)
        }

        thread = Thread(
            { runCaptureLoop(initial, onPcmChunk, ::reportError) },
            "story-pcm-mic",
        ).apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun runCaptureLoop(
        initial: OpenedCandidate,
        onPcmChunk: (bytes: ByteArray, length: Int) -> Unit,
        reportError: (String) -> Unit,
    ) {
        var current: OpenedCandidate = initial
        var buf = ByteArray(current.chunkBytes)
        var candidateStartMs = System.currentTimeMillis()
        var seenNonZero = false
        var readBytes = 0L
        var zeroReadStartMs = 0L
        var fallbackExhausted = false
        var levelWindowStartMs = System.currentTimeMillis()
        var levelPeak = 0

        fun tryHotSwitch(): Boolean {
            if (fallbackExhausted) return false
            val next = openNextCandidate(current.index + 1, StringBuilder())
            if (next == null) {
                fallbackExhausted = true
                return false
            }
            val prev = current.record
            Log.i(TAG, "hot switch -> ${next.profile.label}")
            synchronized(stateLock) { activeRecord = next.record }
            releaseQuietly(prev)
            current = next
            buf = ByteArray(next.chunkBytes)
            candidateStartMs = System.currentTimeMillis()
            seenNonZero = false
            readBytes = 0L
            zeroReadStartMs = 0L
            return true
        }

        try {
            while (running) {
                val n = try {
                    current.record.read(buf, 0, buf.size)
                } catch (t: Throwable) {
                    if (!running) break
                    if (!tryHotSwitch()) {
                        reportError("麦克风采集失败（${current.profile.label}:${t.message ?: "读取异常"}），请检查是否被其他应用占用")
                        break
                    }
                    continue
                }
                if (!running) break
                when {
                    n < 0 -> if (!tryHotSwitch()) {
                        reportError("麦克风采集失败（${current.profile.label}:${readErrorLabel(n)}），请检查是否被其他应用占用")
                        break
                    }
                    n == 0 -> {
                        val now = System.currentTimeMillis()
                        if (zeroReadStartMs == 0L) zeroReadStartMs = now
                        if (!seenNonZero && !fallbackExhausted && now - candidateStartMs >= 900L &&
                            current.index + 1 < candidates.size && tryHotSwitch()
                        ) {
                            continue
                        }
                        if (now - zeroReadStartMs >= 2500L && (fallbackExhausted || current.index + 1 >= candidates.size)) {
                            reportError("麦克风采集失败（${current.profile.label}:持续无数据），请检查是否被其他应用占用")
                            break
                        }
                        Thread.sleep(10L)
                    }
                    else -> {
                        zeroReadStartMs = 0L
                        readBytes += n
                        if (!seenNonZero && hasNonZeroSample(buf, n)) seenNonZero = true
                        val chunkPeak = peakOf(buf, n)
                        if (chunkPeak > levelPeak) levelPeak = chunkPeak
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - levelWindowStartMs >= 1000L) {
                            Log.i(TAG, "level profile=${current.profile.label} peak=$levelPeak")
                            levelPeak = 0
                            levelWindowStartMs = nowMs
                        }
                        val thresholdBytes = (current.profile.sampleRate.toLong() * 2L * 900L) / 1000L
                        if (!seenNonZero && !fallbackExhausted && current.index + 1 < candidates.size &&
                            (System.currentTimeMillis() - candidateStartMs >= 900L || readBytes >= thresholdBytes) &&
                            tryHotSwitch()
                        ) {
                            continue
                        }
                        val out16k = if (current.profile.sampleRate == FrontierProtocol.SAMPLE_RATE) {
                            buf.copyOf(n)
                        } else {
                            PcmResampler.resampleMono16(buf, n, current.profile.sampleRate, FrontierProtocol.SAMPLE_RATE)
                        }
                        if (out16k.isNotEmpty() && running) onPcmChunk(out16k, out16k.size)
                    }
                }
            }
        } finally {
            running = false
            synchronized(stateLock) { if (activeRecord === current.record) activeRecord = null }
            releaseQuietly(current.record)
            abandonAudioFocus()
        }
    }

    override fun stop() {
        running = false
        val rec = synchronized(stateLock) { activeRecord }
        try { rec?.stop() } catch (_: Exception) {}
        thread?.join(1500L)
        thread = null
        abandonAudioFocus()
    }

    @SuppressLint("MissingPermission")
    private fun openNextCandidate(startIndex: Int, lastError: StringBuilder): OpenedCandidate? {
        for (i in startIndex until candidates.size) {
            val profile = candidates[i]
            val minBuf = AudioRecord.getMinBufferSize(profile.sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) {
                Log.w(TAG, "candidate ${profile.label}: 不支持该采样率")
                lastError.setLength(0); lastError.append("${profile.label}:不支持采样率")
                continue
            }
            val chunkBytes = (profile.sampleRate / 25) * 2 // exact 40ms mono S16_LE
            var record: AudioRecord? = null
            try {
                record = AudioRecord.Builder()
                    .setAudioSource(profile.audioSource)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(profile.sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(maxOf(minBuf * 2, chunkBytes * 4))
                    .build()
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    Log.w(TAG, "candidate ${profile.label}: 初始化失败 state=${record.state}")
                    releaseQuietly(record); lastError.setLength(0); lastError.append("${profile.label}:初始化失败"); continue
                }
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    Log.w(TAG, "candidate ${profile.label}: 未进入录音状态 state=${record.recordingState}")
                    releaseQuietly(record); lastError.setLength(0); lastError.append("${profile.label}:未进入录音状态"); continue
                }
                Log.i(TAG, "capture started profile=${profile.label}")
                return OpenedCandidate(record, profile, i, chunkBytes)
            } catch (t: Throwable) {
                Log.w(TAG, "candidate ${profile.label}: 异常 ${t.javaClass.simpleName} ${t.message}")
                releaseQuietly(record)
                lastError.setLength(0); lastError.append("${profile.label}:${t.message ?: t.javaClass.simpleName}")
            }
        }
        return null
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            synchronized(stateLock) { activeFocusRequest = req }
            am.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        val req = synchronized(stateLock) { val prev = activeFocusRequest; activeFocusRequest = null; prev } ?: return
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
    }

    private fun releaseQuietly(record: AudioRecord?) {
        if (record == null) return
        try { if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop() } catch (_: Exception) {}
        try { record.release() } catch (_: Exception) {}
    }

    private fun hasNonZeroSample(buf: ByteArray, length: Int): Boolean {
        var i = 0
        while (i + 1 < length) {
            if (buf[i].toInt() != 0 || buf[i + 1].toInt() != 0) return true
            i += 2
        }
        return false
    }

    private fun peakOf(buf: ByteArray, length: Int): Int {
        var peak = 0
        var i = 0
        while (i + 1 < length) {
            val raw = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
            val v = raw.toShort().toInt()
            val a = if (v < 0) -v else v
            if (a > peak) peak = a
            i += 2
        }
        return peak
    }

    private fun readErrorLabel(code: Int): String = when (code) {
        AudioRecord.ERROR_INVALID_OPERATION -> "ERROR_INVALID_OPERATION"
        AudioRecord.ERROR_BAD_VALUE -> "ERROR_BAD_VALUE"
        AudioRecord.ERROR_DEAD_OBJECT -> "ERROR_DEAD_OBJECT"
        else -> "ERROR($code)"
    }
}

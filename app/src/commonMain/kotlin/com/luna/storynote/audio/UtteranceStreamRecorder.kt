package com.luna.storynote.audio

import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.ArrayDeque
import java.util.UUID

data class CommittedUtterance(
    val takeId: String,
    val takeFile: File,
    val takeDurationMs: Long,
    val text: String,
    val uttStartMs: Long,
    val uttEndMs: Long,
    val vadPauseMs: List<Long> = emptyList(),
)

/**
 * Streams continuous 16kHz S16_LE PCM to Doubao Frontier, recording one continuous `AudioTake` WAV
 * per recording session, syncing its header on each finalized VAD commit, and emitting `[uttStartMs, uttEndMs]`
 * spans inside the take.
 */
class UtteranceStreamRecorder(
    private val authRepo: DoubaoAuthRepository,
    private val httpClient: OkHttpClient,
    private val newTakeWavFile: (takeId: String) -> File,
    private val singleUtteranceMode: Boolean = false,
    private val onLiveDraft: (draftText: String, voiceLevel: Float) -> Unit,
    private val onUtteranceCommitted: (CommittedUtterance) -> Unit,
    private val onAutoFinishedSingle: () -> Unit = {},
    private val onError: (String) -> Unit = {},
    private val noPcmTimeoutMs: Long = 2000L,
    private val silentTimeoutMs: Long = 3000L,
    private val connectTimeoutMs: Long = 6500L,
) {
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()
    private val frameQueue = ArrayDeque<ByteArray>()
    private val pcmStaging = ByteArrayOutputStream(4096)
    private val currentUtterancePcm = ByteArrayOutputStream(64_000)
    private val reportedErrorKeys = HashSet<String>()

    private val takeId: String = "take_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    private val takeFile: File by lazy { newTakeWavFile(takeId) }
    private var takeWriter: WavFileStreamWriter? = null
    private val startedAtMs: Long = System.currentTimeMillis()
    private var totalPcmBytesReceived: Long = 0L
    private var heardMeaningfulSound: Boolean = false
    private var noPcmHintEmitted: Boolean = false
    private var silentHintEmitted: Boolean = false

    @Volatile
    private var stopping = false

    @Volatile
    private var cancelled = false

    @Volatile
    private var latestDraftSnapshot: String = ""

    @Volatile
    private var latestRms: Float = 0f

    @Volatile
    private var hasProducedAnyText: Boolean = false

    private var consecutiveConnectFailures: Int = 0
    private var lastAuthInvalidateMs: Long = 0L

    private companion object {
        /** 凭证作废的最小间隔，避免服务端持续报错时反复注册虚拟设备。 */
        private const val AUTH_INVALIDATE_COOLDOWN_MS = 5L * 60L * 1000L
    }

    private val worker = Thread({ runWorker() }, "utterance-stream-recorder").apply {
        isDaemon = true
        start()
    }

    fun pushMicPcm(bytes: ByteArray, length: Int) {
        if (length <= 0 || stopping || cancelled) return
        val rms = WavFileStreamWriter.computeNormalizedRms(bytes, length)
        latestRms = rms
        var shouldEmitSilentHint = false
        synchronized(lock) {
            if (stopping || cancelled) return
            totalPcmBytesReceived += length
            if (rms >= PcmResampler.NOISE_FLOOR_RMS) {
                heardMeaningfulSound = true
            } else if (!heardMeaningfulSound && !hasProducedAnyText && !silentHintEmitted &&
                (System.currentTimeMillis() - startedAtMs) >= silentTimeoutMs
            ) {
                silentHintEmitted = true
                shouldEmitSilentHint = true
            }
            pcmStaging.write(bytes, 0, length)
            val staged = pcmStaging.toByteArray()
            pcmStaging.reset()
            var off = 0
            while (off + FrontierProtocol.PCM_FRAME_BYTES <= staged.size) {
                frameQueue.addLast(staged.copyOfRange(off, off + FrontierProtocol.PCM_FRAME_BYTES))
                off += FrontierProtocol.PCM_FRAME_BYTES
            }
            if (off < staged.size) {
                pcmStaging.write(staged, off, staged.size - off)
            }
            lock.notifyAll()
        }
        onLiveDraft(latestDraftSnapshot, rms)
        if (shouldEmitSilentHint) {
            emitThrottledError("silent_pcm", "没听到声音，靠近麦克风试试")
        }
    }

    fun finishGracefully(timeoutMs: Long = 8000L) {
        synchronized(lock) {
            if (!stopping) {
                val rem = pcmStaging.toByteArray()
                pcmStaging.reset()
                if (rem.isNotEmpty()) {
                    val pad = ByteArray(FrontierProtocol.PCM_FRAME_BYTES)
                    System.arraycopy(rem, 0, pad, 0, minOf(rem.size, pad.size))
                    frameQueue.addLast(pad)
                }
                stopping = true
                lock.notifyAll()
            }
        }
        worker.join(timeoutMs)
    }

    fun cancel() {
        synchronized(lock) {
            cancelled = true
            frameQueue.clear()
            pcmStaging.reset()
            currentUtterancePcm.reset()
            lock.notifyAll()
        }
        worker.join(1500L)
        closeTakeWriter()
    }

    private fun closeTakeWriter() {
        val w = synchronized(lock) {
            val prev = takeWriter
            takeWriter = null
            prev
        }
        w?.close()
    }

    private fun flushUtteranceBatch(chunks: List<DrainedUtteranceChunk>, nextActiveDraft: String = "") {
        val validChunks = chunks
            .map { it.copy(text = it.text.trim()) }
            .filter { it.text.isNotEmpty() && TranscriptUtils.hasSpeechChars(it.text) }
        if (validChunks.isEmpty()) return
        val validTexts = validChunks.map { it.text }
        val retainTailMs = validChunks.last().retainTailMs

        val rawWindowPcm: ByteArray
        synchronized(lock) {
            val fullPcm = currentUtterancePcm.toByteArray()
            currentUtterancePcm.reset()
            val retainBytes = ((retainTailMs * FrontierProtocol.SAMPLE_RATE) / 1000L).toInt() * 2
            val safeRetain = if (retainBytes > 0 && fullPcm.size > retainBytes * 3) {
                retainBytes - (retainBytes % 2)
            } else 0
            if (safeRetain > 0) {
                rawWindowPcm = fullPcm.copyOfRange(0, fullPcm.size - safeRetain)
                currentUtterancePcm.write(fullPcm, fullPcm.size - safeRetain, safeRetain)
            } else {
                rawWindowPcm = fullPcm
            }
        }

        val slices = TranscriptUtils.splitPcmForUtteranceBatch(rawWindowPcm, validTexts)
        val writer = synchronized(lock) {
            takeWriter ?: WavFileStreamWriter(takeFile).also { takeWriter = it }
        }

        hasProducedAnyText = true
        latestDraftSnapshot = nextActiveDraft
        onLiveDraft(nextActiveDraft, if (nextActiveDraft.isNotEmpty()) latestRms else 0f)

        for (idx in validTexts.indices) {
            val cleanText = validTexts[idx]
            val sliceRaw = slices.getOrElse(idx) { ByteArray(0) }
            val expectedMinMs = (TranscriptUtils.spokenUnitCount(cleanText) * 110L).coerceIn(380L, 4500L)
            val trimmedPcm = TranscriptUtils.trimSilenceEdges(sliceRaw, expectedMinMs = expectedMinMs)
            val normalizedPcm = TranscriptUtils.normalizeQuietSpeech(trimmedPcm)
            val localPauses = TranscriptUtils.detectPauseOffsetsMs(normalizedPcm)

            if (writer.dataBytes > 0L) {
                writer.appendSilenceMs(220)
            }
            val uttStartMs = writer.durationMs
            writer.appendPcm(normalizedPcm, normalizedPcm.size)
            val uttEndMs = writer.durationMs
            writer.syncHeader()

            onUtteranceCommitted(
                CommittedUtterance(
                    takeId = takeId,
                    takeFile = takeFile,
                    takeDurationMs = uttEndMs,
                    text = cleanText,
                    uttStartMs = uttStartMs,
                    uttEndMs = uttEndMs,
                    vadPauseMs = localPauses.map { uttStartMs + it },
                ),
            )
        }
    }

    private fun emitThrottledError(key: String, message: String) {
        if (cancelled) return
        val shouldEmit = synchronized(lock) { reportedErrorKeys.add(key) }
        if (shouldEmit) onError(message)
    }

    private fun resetErrorKey(key: String) {
        synchronized(lock) { reportedErrorKeys.remove(key) }
    }

    private fun runWorker() {
        var activeSocket: DoubaoLiveWsSession? = null
        var sessionAudioSec = 0.0
        var silenceRunSec = 0.0
        var sentFrames = 0L

        try {
            while (true) {
                var emitNoPcm = false
                val frame: ByteArray? = synchronized(lock) {
                    while (frameQueue.isEmpty() && !stopping && !cancelled) {
                        if (totalPcmBytesReceived == 0L && !noPcmHintEmitted &&
                            (System.currentTimeMillis() - startedAtMs) >= noPcmTimeoutMs
                        ) {
                            noPcmHintEmitted = true
                            emitNoPcm = true
                            break
                        }
                        lock.wait(250L)
                    }
                    if (cancelled) return
                    if (emitNoPcm) null else if (frameQueue.isNotEmpty()) frameQueue.removeFirst() else null
                }
                if (emitNoPcm) {
                    emitThrottledError("no_pcm", "麦克风没有声音输入")
                    continue
                }
                if (frame == null) break

                if (activeSocket == null || activeSocket.isClosed) {
                    val closedReason = activeSocket?.lastFailureReason
                    val closedCode = activeSocket?.lastStatusCode
                    val closedFrames = activeSocket?.framesSent ?: 0L
                    activeSocket?.close()
                    // 会话刚建立就被服务端拒绝（几乎没发过音频），基本是缓存的 app_key 失效：
                    // 作废凭证并重新注册，否则会一直拿同一个坏 key 疯狂重连。
                    if (closedCode != null && closedFrames < 25L &&
                        System.currentTimeMillis() - lastAuthInvalidateMs > AUTH_INVALIDATE_COOLDOWN_MS
                    ) {
                        println("StoryNoteAsr: 会话被拒绝 code=$closedCode，作废凭证重注册")
                        lastAuthInvalidateMs = System.currentTimeMillis()
                        authRepo.invalidate()
                    }
                    activeSocket = openLiveWsSession(previousFailure = closedReason)
                    if (activeSocket == null) {
                        synchronized(lock) {
                            if (latestDraftSnapshot.isEmpty() && silenceRunSec >= 5.0 &&
                                currentUtterancePcm.size() > FrontierProtocol.SAMPLE_RATE * 2 * 8
                            ) {
                                val tail = currentUtterancePcm.toByteArray()
                                currentUtterancePcm.reset()
                                val keep = FrontierProtocol.SAMPLE_RATE * 2 * 2
                                currentUtterancePcm.write(tail, tail.size - keep, keep)
                            }
                            currentUtterancePcm.write(frame)
                        }
                        consecutiveConnectFailures++
                        if (!cancelled && !stopping) {
                            val backoff = (350L shl (consecutiveConnectFailures - 1).coerceAtMost(4)).coerceAtMost(5000L)
                            Thread.sleep(backoff)
                        }
                        if (consecutiveConnectFailures >= 6 && !cancelled && !stopping) {
                            emitThrottledError("asr_down", closedReason ?: "语音服务暂时不可用，请稍后重试")
                        }
                        continue
                    }
                    consecutiveConnectFailures = 0
                    resetErrorKey("asr_connect")
                    resetErrorKey("asr_down")
                    sessionAudioSec = 0.0
                    silenceRunSec = 0.0
                }

                val silent = TranscriptUtils.isFrameSilent(frame, peakThreshold = 140)
                val dur = frame.size.toDouble() / (FrontierProtocol.SAMPLE_RATE * 2.0)
                sessionAudioSec += dur
                silenceRunSec = if (silent) (silenceRunSec + dur) else 0.0

                synchronized(lock) {
                    if (latestDraftSnapshot.isEmpty() && silenceRunSec >= 5.0 &&
                        currentUtterancePcm.size() > FrontierProtocol.SAMPLE_RATE * 2 * 8
                    ) {
                        val tail = currentUtterancePcm.toByteArray()
                        currentUtterancePcm.reset()
                        val keep = FrontierProtocol.SAMPLE_RATE * 2 * 2
                        currentUtterancePcm.write(tail, tail.size - keep, keep)
                    }
                    currentUtterancePcm.write(frame)
                }

                val sentOk = activeSocket.sendPcmFrame(frame)
                sentFrames++
                if (sentFrames % 50L == 0L) {
                    println("StoryNoteAsr: 已发送 ${sentFrames} 帧, rms=$latestRms")
                }
                if (!sentOk) {
                    val failReason = activeSocket.lastFailureReason
                    activeSocket.close()
                    activeSocket = null
                    if (failReason != null) emitThrottledError("asr_runtime", failReason)
                    continue
                }

                val readyBatch = activeSocket.drainCommittedUtterances()
                if (readyBatch.isNotEmpty()) {
                    flushUtteranceBatch(readyBatch, nextActiveDraft = activeSocket.currentDraft())
                    if (singleUtteranceMode) {
                        stopping = true
                        activeSocket.finishAndDrain(1200L)
                        activeSocket.close()
                        onAutoFinishedSingle()
                        return
                    }
                }

                // 豆包流式 ASR 在单次会话连续说话 ~41 秒后会静默清零 index=0 缓存。
                // 在自然停顿（>=10s 且停顿 >=0.50s，或 >=20s 且停顿 >=0.25s）以及 33s 硬上限前
                // 主动收尾落盘并无缝重开会话，既让长讲述逐段实时落到书页上，又彻底避开 41s 丢字悬崖。
                val hasDraft = activeSocket.currentDraft().isNotBlank()
                val shouldProactiveRollover = !singleUtteranceMode && (
                    (sessionAudioSec >= 10.0 && silenceRunSec >= 0.50 && hasDraft) ||
                        (sessionAudioSec >= 20.0 && silenceRunSec >= 0.25 && hasDraft) ||
                        sessionAudioSec >= 33.0
                    )
                if (shouldProactiveRollover) {
                    val leftoverTxt = activeSocket.finishAndDrain(2500L)
                    val tailBatch = buildList {
                        addAll(activeSocket.drainCommittedUtterances())
                        if (leftoverTxt.isNotEmpty()) add(DrainedUtteranceChunk(leftoverTxt))
                    }
                    if (tailBatch.isNotEmpty()) flushUtteranceBatch(tailBatch)
                    activeSocket.close()
                    activeSocket = null
                }
            }

            if (activeSocket != null && !cancelled) {
                val tailTxt = activeSocket.finishAndDrain(4500L)
                val finalBatch = buildList {
                    addAll(activeSocket.drainCommittedUtterances())
                    if (tailTxt.isNotEmpty()) add(DrainedUtteranceChunk(tailTxt))
                }
                if (finalBatch.isNotEmpty()) {
                    flushUtteranceBatch(finalBatch)
                }
            }
        } catch (e: Exception) {
            if (!cancelled) onError(e.message ?: "语音识别中断")
        } finally {
            activeSocket?.close()
            closeTakeWriter()
        }
    }

    private fun openLiveWsSession(previousFailure: String? = null): DoubaoLiveWsSession? {
        var lastReason: String? = previousFailure
        for (attempt in 0..1) {
            if (cancelled || stopping) return null
            try {
                val creds = authRepo.resolve(forceRefresh = attempt > 0)
                println("StoryNoteAsr: 尝试连接 attempt=$attempt host=${creds.wsUrl.substringAfter("://").substringBefore('/')}")
                val s = DoubaoLiveWsSession(creds, httpClient) { draft ->
                    latestDraftSnapshot = draft
                    if (draft.isNotBlank()) hasProducedAnyText = true
                    onLiveDraft(draft, latestRms)
                }
                if (s.connect(connectTimeoutMs)) {
                    println("StoryNoteAsr: 连接成功")
                    return s
                }
                lastReason = s.lastFailureReason ?: lastReason ?: "语音识别服务连接失败"
                println("StoryNoteAsr: 连接失败 reason=$lastReason")
                s.close()
            } catch (e: Exception) {
                lastReason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                println("StoryNoteAsr: 连接异常 ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        if (!cancelled && !stopping) {
            emitThrottledError("asr_connect", lastReason ?: "无法连接语音服务，请检查网络")
        }
        return null
    }
}

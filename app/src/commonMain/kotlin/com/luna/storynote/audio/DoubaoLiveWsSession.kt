package com.luna.storynote.audio

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.ArrayDeque
import java.util.UUID

internal data class DrainedUtteranceChunk(
    val text: String,
    /**
     * When non-zero, this chunk was auto-committed because the streaming ASR silently reset its
     * rolling buffer while new speech was already arriving; retain this trailing audio duration
     * for the next in-progress utterance.
     */
    val retainTailMs: Long = 0L,
)

internal class DoubaoLiveWsSession(
    private val creds: DoubaoCredentials,
    private val httpClient: OkHttpClient,
    private val onInterimChanged: (String) -> Unit,
) {
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val sLock = Object()
    private val sessionId = UUID.randomUUID().toString().uppercase()
    private var ws: WebSocket? = null
    private var ready = false
    var isClosed = false
        private set

    @Volatile
    var lastFailureReason: String? = null
        private set

    @Volatile
    var lastStatusCode: Long? = null
        private set

    @Volatile
    var framesSent: Long = 0L
        private set

    private val committedQueue = ArrayDeque<DrainedUtteranceChunk>()
    private val finalizedIndices = HashSet<Int>()
    private val partialByIndex = HashMap<Int, String>()

    fun connect(timeoutMs: Long): Boolean {
        val req = Request.Builder()
            .url(creds.wsUrl)
            .header("User-Agent", DoubaoCredentials.ANDROID_USER_AGENT)
            .header("proto-version", "v2")
            .header("x-custom-keepalive", "true")
            .header("x-keepalive-interval", "3")
            .header("x-keepalive-timeout", "3600")
            .build()

        ws = httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(FrontierProtocol.buildPacket(creds.appKey, "StartTask", "", null, sessionId).toByteString())
                    webSocket.send(
                        FrontierProtocol.buildPacket(
                            creds.appKey,
                            "StartSession",
                            FrontierProtocol.buildSessionConfig(),
                            null,
                            sessionId,
                        ).toByteString(),
                    )
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val parsed = FrontierProtocol.parseResponse(bytes.toByteArray()) ?: return
                    var draftToEmit: String? = null
                    synchronized(sLock) {
                        if (parsed.statusCode != 20_000_000L) {
                            val detail = parsed.payloadJson?.let { p ->
                                p.optString("message", "").ifBlank { p.optString("err_msg", "") }
                            }.orEmpty()
                            println("StoryNoteAsr: 服务端返回异常 code=${parsed.statusCode} detail=$detail")
                            val suffix = if (detail.isNotBlank()) ":$detail" else ""
                            lastStatusCode = parsed.statusCode
                            lastFailureReason = "语音识别服务异常 (code=${parsed.statusCode}$suffix)"
                            isClosed = true
                            sLock.notifyAll()
                            return
                        }
                        when (parsed.event) {
                            "SessionStarted" -> ready = true
                            "SessionFinished", "TaskFinished" -> isClosed = true
                        }
                        val results = parsed.payloadJson?.optJSONArray("results")
                        if (results != null) {
                            for (i in 0 until results.length()) {
                                val item = results.optJSONObject(i) ?: continue
                                val txt = item.optString("text", "").trim()
                                if (txt.isEmpty() || !TranscriptUtils.hasSpeechChars(txt)) continue
                                val idx = if (item.has("index") && !item.isNull("index")) item.optInt("index", 0) else 0
                                if (idx in finalizedIndices) continue

                                val extra = item.optJSONObject("extra")
                                val nonStream = extra?.optBoolean("nonstream_result", false) == true
                                val isInterim = if (item.has("is_interim")) item.optBoolean("is_interim", true) else true
                                val vadFin = item.optBoolean("is_vad_finished", false)
                                val isTerm = nonStream || (!isInterim && vadFin)

                                val prevPartial = partialByIndex[idx]
                                if (!prevPartial.isNullOrBlank() &&
                                    TranscriptUtils.isLikelyServerWindowReset(prevPartial, txt)
                                ) {
                                    println("StoryNoteAsr: 检测到流式窗口重置，自动落盘前段 ${prevPartial.length} 字")
                                    committedQueue.addLast(
                                        DrainedUtteranceChunk(text = prevPartial, retainTailMs = RESET_RETAIN_TAIL_MS),
                                    )
                                }

                                if (isTerm) {
                                    finalizedIndices.add(idx)
                                    partialByIndex.remove(idx)
                                    committedQueue.addLast(DrainedUtteranceChunk(text = txt))
                                    draftToEmit = composeActiveDraftUnlocked()
                                } else {
                                    partialByIndex[idx] = txt
                                    draftToEmit = composeActiveDraftUnlocked()
                                }
                            }
                        }
                        sLock.notifyAll()
                    }
                    val emitVal = draftToEmit
                    if (emitVal != null) onInterimChanged(emitVal)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    synchronized(sLock) {
                        if (lastFailureReason == null && (!ready || code != 1000)) {
                            val detail = if (reason.isNotBlank()) ":$reason" else ""
                            lastFailureReason = "语音连接已关闭 (code=$code$detail)"
                        }
                        isClosed = true
                        sLock.notifyAll()
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    synchronized(sLock) {
                        val httpPart = response?.let { "HTTP ${it.code}" }
                        val msgPart = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                        lastFailureReason = if (httpPart != null) {
                            "语音识别连接失败 ($httpPart: $msgPart)"
                        } else {
                            "语音识别连接失败 ($msgPart)"
                        }
                        isClosed = true
                        sLock.notifyAll()
                    }
                }
            },
        )

        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(sLock) {
            while (!ready && !isClosed) {
                val rem = deadline - System.currentTimeMillis()
                if (rem <= 0L) {
                    if (lastFailureReason == null) lastFailureReason = "语音识别连接超时，请检查网络"
                    return false
                }
                sLock.wait(rem)
            }
            return ready && !isClosed
        }
    }

    fun currentDraft(): String = synchronized(sLock) { composeActiveDraftUnlocked() }

    private fun composeActiveDraftUnlocked(): String =
        partialByIndex.entries.sortedBy { it.key }.joinToString("") { it.value }

    fun sendPcmFrame(frame: ByteArray): Boolean {
        val s = ws ?: return false
        if (isClosed) return false
        val meta = "{\"timestamp_ms\":${System.currentTimeMillis()}}"
        val ok = s.send(FrontierProtocol.buildPacket("", "TaskRequest", meta, frame, sessionId).toByteString())
        if (ok) framesSent++
        return ok
    }

    fun drainCommittedUtterances(): List<DrainedUtteranceChunk> = synchronized(sLock) {
        if (committedQueue.isEmpty()) return emptyList()
        val out = ArrayList<DrainedUtteranceChunk>(committedQueue.size)
        while (committedQueue.isNotEmpty()) {
            out.add(committedQueue.removeFirst())
        }
        out
    }

    fun finishAndDrain(timeoutMs: Long): String {
        val s = ws
        if (s != null && !isClosed) {
            s.send(FrontierProtocol.buildPacket(creds.appKey, "FinishSession", "", null, sessionId).toByteString())
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(sLock) {
                while (!isClosed) {
                    val rem = deadline - System.currentTimeMillis()
                    if (rem <= 0L) break
                    sLock.wait(rem)
                }
            }
        }
        return synchronized(sLock) {
            val left = composeActiveDraftUnlocked()
            partialByIndex.clear()
            left
        }
    }

    fun close() {
        synchronized(sLock) {
            isClosed = true
            sLock.notifyAll()
        }
        ws?.close(1000, "bye")
        ws = null
    }

    companion object {
        private const val RESET_RETAIN_TAIL_MS = 650L
    }
}

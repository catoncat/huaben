package com.luna.storynote

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.FileProvider
import com.luna.storynote.audio.WavAudioFiles
import com.luna.storynote.model.AiGatewayConfig
import com.luna.storynote.model.StoryBook
import com.luna.storynote.storage.BookExportMode
import com.luna.storynote.storage.BookExporter
import com.luna.storynote.storage.BookJsonCodec
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

@Composable
actual fun rememberPlatformBookFontFamily(): FontFamily = FontFamily.Serif

actual fun decodeFileToImageBitmap(file: File): ImageBitmap? {
    if (!file.isFile || !file.canRead() || file.length() <= 0L) return null
    return try {
        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

actual fun decodeBytesToImageBitmap(bytes: ByteArray): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

class AndroidPlatformEnvironment(
    private val appContext: Context,
    private val activityProvider: () -> Activity?,
) : PlatformEnvironment {
    override val storageRoot: File = appContext.getExternalFilesDir(null) ?: appContext.filesDir
    override val privateConfigDir: File = appContext.filesDir
    override val authCacheFile: File = File(privateConfigDir, "doubao_auth.json")

    private var wakeLock: PowerManager.WakeLock? = null
    private val ttsLock = Any()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitFailed = false
    private var ttsSupportsEnglish = false
    private var ttsCurrentLocale: Locale = Locale.CHINA
    private var pendingUtterance: String? = null
    private var pendingUtteranceId: String? = null
    private var pendingCompletion: (() -> Unit)? = null
    private var activeUtteranceId: String? = null
    private var activeCompletion: (() -> Unit)? = null
    private var nextUtteranceSeq = 0L

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.CHINA)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.CHINESE)
                }
                ttsSupportsEnglish = (tts?.isLanguageAvailable(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
                ttsCurrentLocale = Locale.CHINA
                tts?.setSpeechRate(0.86f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) = finishTtsUtterance(utteranceId)

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finishTtsUtterance(utteranceId)

                    override fun onError(utteranceId: String?, errorCode: Int) = finishTtsUtterance(utteranceId)

                    override fun onStop(utteranceId: String?, interrupted: Boolean) =
                        finishTtsUtterance(utteranceId)
                })
                val queued = synchronized(ttsLock) {
                    ttsReady = true
                    val q = Triple(pendingUtterance, pendingUtteranceId, pendingCompletion)
                    pendingUtterance = null
                    pendingUtteranceId = null
                    pendingCompletion = null
                    q
                }
                val (word, utteranceId, completion) = queued
                if (!word.isNullOrBlank() && utteranceId != null) {
                    var failedImmediate: (() -> Unit)? = null
                    synchronized(ttsLock) {
                        if (ttsReady) {
                            applyTtsLocaleLocked(tts, word)
                            activeUtteranceId = utteranceId
                            activeCompletion = completion
                            val rc = tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                            if (rc == null || rc == TextToSpeech.ERROR) {
                                activeUtteranceId = null
                                activeCompletion = null
                                failedImmediate = completion
                            }
                        }
                    }
                    failedImmediate?.invoke()
                }
            } else {
                val droppedCompletion = synchronized(ttsLock) {
                    ttsInitFailed = true
                    val cb = pendingCompletion
                    pendingUtterance = null
                    pendingUtteranceId = null
                    pendingCompletion = null
                    cb
                }
                droppedCompletion?.invoke()
            }
        }
    }

    private fun applyTtsLocaleLocked(engine: TextToSpeech?, text: String) {
        if (engine == null || !ttsSupportsEnglish) return
        val wantsEnglish = text.any { (it in 'a'..'z') || (it in 'A'..'Z') } &&
            text.none { it.code in 0x4E00..0x9FFF || it.code in 0x3400..0x4DBF }
        val target = if (wantsEnglish) Locale.US else Locale.CHINA
        if (ttsCurrentLocale != target) {
            val rc = engine.setLanguage(target)
            if (rc != TextToSpeech.LANG_MISSING_DATA && rc != TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsCurrentLocale = target
            }
        }
    }

    private fun finishTtsUtterance(utteranceId: String?) {
        var completion: (() -> Unit)? = null
        synchronized(ttsLock) {
            if (utteranceId != null && utteranceId == activeUtteranceId) {
                activeUtteranceId = null
                completion = activeCompletion
                activeCompletion = null
            }
        }
        completion?.invoke()
    }

    override fun createPcmMic(): PlatformPcmMic = AndroidPcmMic(appContext)

    override fun createAudioPlayer(): PlatformAudioPlayer = AndroidClipPlayer()

    override fun speakStandardWord(word: String) {
        speakStandardWordAndAwait(word) {}
    }

    override fun speakStandardWordAndAwait(word: String, onCompleted: () -> Unit): Boolean {
        if (word.isBlank()) {
            onCompleted()
            return true
        }
        val utteranceId = "word_tts_${nextUtteranceSeq++}"
        return synchronized(ttsLock) {
            if (ttsInitFailed) {
                false
            } else if (!ttsReady) {
                pendingUtterance = word
                pendingUtteranceId = utteranceId
                pendingCompletion = onCompleted
                true
            } else {
                val engine = tts
                if (engine == null) {
                    false
                } else {
                    // Flush drops the previous utterance; its stale progress callback is ignored
                    // because activeUtteranceId no longer matches.
                    applyTtsLocaleLocked(engine, word)
                    activeUtteranceId = utteranceId
                    activeCompletion = onCompleted
                    val result = engine.speak(word, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                    if (result == TextToSpeech.ERROR) {
                        activeUtteranceId = null
                        activeCompletion = null
                        false
                    } else {
                        true
                    }
                }
            }
        }
    }

    override fun stopSpeaking() {
        synchronized(ttsLock) {
            pendingUtterance = null
            pendingUtteranceId = null
            pendingCompletion = null
            activeUtteranceId = null
            activeCompletion = null
            tts?.stop()
        }
    }

    override fun loadDefaultAiConfig(): AiGatewayConfig = AiGatewayConfig()

    override fun openStrokeAssetStream(): InputStream? =
        try {
            appContext.assets.open("strokes.bin.gz")
        } catch (_: Exception) {
            null
        }

    override fun setKeepScreenAwake(keepAwake: Boolean) {
        val act = activityProvider()
        act?.runOnUiThread {
            if (keepAwake) {
                act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        if (keepAwake) {
            releaseWakeLock()
            try {
                val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StoryNote::BookRecLock").apply {
                    acquire(45 * 60 * 1000L)
                }
            } catch (_: Exception) {
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    override fun exportBook(book: StoryBook, mode: BookExportMode): String {
        val act = activityProvider() ?: return "当前无法调起系统分享"
        val authority = "${appContext.packageName}.fileprovider"
        val exportRoot = File(storageRoot, "exports").apply { mkdirs() }
        val safeTitle = BookExporter.sanitizeFileName(book.title)
        return try {
            when (mode) {
                BookExportMode.TEXT_ONLY -> {
                    val text = BookJsonCodec.renderBookMarkdown(book)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "《${book.title}》")
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    act.runOnUiThread {
                        act.startActivity(Intent.createChooser(intent, "分享故事文字"))
                    }
                    "已打开故事文字分享"
                }
                BookExportMode.AUDIO_ONLY -> {
                    val wavDest = File(exportRoot, "${safeTitle}_完整录音.wav")
                    val merged = BookExporter.exportMergedAudio(book, wavDest)
                        ?: return "这本书还没有录制原声"
                    val uri = FileProvider.getUriForFile(appContext, authority, merged.first)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "audio/wav"
                        putExtra(Intent.EXTRA_SUBJECT, "《${book.title}》完整录音")
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    act.runOnUiThread {
                        act.startActivity(Intent.createChooser(intent, "分享完整故事录音"))
                    }
                    val secs = merged.second.toInt().coerceAtLeast(1)
                    "完整录音已合成（约 ${secs} 秒），请选择分享方式"
                }
                BookExportMode.FULL_BUNDLE -> {
                    val bundleDir = File(exportRoot, safeTitle)
                    val res = BookExporter.exportBookBundle(book, bundleDir)
                    val uri = FileProvider.getUriForFile(appContext, authority, res.zipBundleFile)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_SUBJECT, "《${book.title}》故事包（录音+图文）")
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    act.runOnUiThread {
                        act.startActivity(Intent.createChooser(intent, "分享整本故事包"))
                    }
                    if (res.mergedAudioFile != null) "已打包完整录音、拼音绘本与插画" else "已打包拼音绘本与插画"
                }
            }
        } catch (e: Exception) {
            "导出失败：${e.message ?: "请检查存储权限"}"
        }
    }

    override fun installUpdateApk(apkFile: File): String? {
        if (!apkFile.isFile) return "安装包文件不存在"
        val act = activityProvider() ?: return "无法启动系统安装界面"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appContext.packageManager.canRequestPackageInstalls()) {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                act.runOnUiThread { act.startActivity(settingsIntent) }
                return "请先开启「允许安装未知应用」，开启后再点一次安装"
            }
            val authority = "${appContext.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(appContext, authority, apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            act.runOnUiThread { act.startActivity(installIntent) }
            "已唤起系统安装器"
        } catch (e: Exception) {
            "唤起安装器失败：${e.message ?: "未知错误"}"
        }
    }

    override fun openExternalUrl(url: String) {
        val act = activityProvider() ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            act.runOnUiThread { act.startActivity(intent) }
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        releaseWakeLock()
        synchronized(ttsLock) {
            pendingUtterance = null
            ttsReady = false
            tts?.shutdown()
            tts = null
        }
    }
}

/**
 * Direct PCM [AudioTrack] clip player for Android.
 * Eliminates temp WAV file writes, `fd.sync()` stalls on the main thread, and MediaPlayer
 * codec/Binder glitches on Huawei/HarmonyOS devices that previously caused dropped clauses.
 */
private class AndroidClipPlayer : PlatformAudioPlayer {
    private val lock = Any()

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var playThread: Thread? = null

    @Volatile
    private var stopped = false

    @Volatile
    private var activePlaying = false

    override fun playRange(wavFile: File, startMs: Long, endMs: Long, onCompleted: () -> Unit) {
        stop()
        if (!wavFile.isFile || !wavFile.canRead() || wavFile.length() <= 44L) {
            return
        }
        val slice = try {
            WavAudioFiles.readPcmRange(wavFile, startMs, endMs)
        } catch (_: Throwable) {
            null
        } ?: return

        val pcm = slice.pcmBytes
        val sliceDurMs = (slice.actualEndMs - slice.actualStartMs).coerceAtLeast(0L)
        if (pcm.isEmpty() || sliceDurMs <= 20L) {
            // Do NOT fire onCompleted() — leave isPlaying=false so AudioPlaybackCoordinator falls back to TTS.
            return
        }

        val fmt = slice.format
        val channelMask = if (fmt.channels >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val encoding = if (fmt.bitsPerSample == 8) AudioFormat.ENCODING_PCM_8BIT else AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioTrack.getMinBufferSize(fmt.sampleRate, channelMask, encoding)
        if (minBuf <= 0) return
        val bufSize = maxOf(minBuf * 2, (fmt.bytesPerSecond / 10L).toInt().coerceAtLeast(4096))

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(fmt.sampleRate)
                        .setChannelMask(channelMask)
                        .setEncoding(encoding)
                        .build(),
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }

        val completedFired = AtomicBoolean(false)
        synchronized(lock) {
            stopped = false
            activeTrack = track
            activePlaying = true
        }

        val totalFrames = (pcm.size / fmt.blockAlign).toLong().coerceAtLeast(1L)
        val bufferDrainCapMs = ((bufSize.toLong() * 1000L) / fmt.bytesPerSecond.coerceAtLeast(1L)) + 160L

        val worker = Thread(
            {
                var wroteAll = false
                try {
                    track.play()
                    var off = 0
                    val chunkSize = 4096
                    while (!stopped && off < pcm.size) {
                        val toWrite = minOf(chunkSize, pcm.size - off)
                        val written = track.write(pcm, off, toWrite, AudioTrack.WRITE_BLOCKING)
                        if (written < 0) {
                            break
                        }
                        if (written == 0) {
                            Thread.sleep(5L)
                            continue
                        }
                        off += written
                    }
                    if (!stopped && off >= pcm.size) {
                        wroteAll = true
                        // Wait cleanly for the AudioTrack hardware buffer to finish playing out the tail.
                        val drainDeadline = System.currentTimeMillis() + bufferDrainCapMs
                        while (!stopped && System.currentTimeMillis() < drainDeadline) {
                            val head = try {
                                track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
                            } catch (_: Throwable) {
                                totalFrames
                            }
                            if (head >= totalFrames) break
                            Thread.sleep(15L)
                        }
                    }
                } catch (_: Throwable) {
                    wroteAll = false
                } finally {
                    synchronized(lock) {
                        if (activeTrack === track) {
                            activeTrack = null
                            activePlaying = false
                        }
                        if (playThread === Thread.currentThread()) playThread = null
                    }
                    runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() }
                    runCatching { track.release() }
                    if (wroteAll && !stopped && completedFired.compareAndSet(false, true)) {
                        onCompleted()
                    }
                }
            },
            "story-clip-player",
        ).apply {
            isDaemon = true
        }
        synchronized(lock) { playThread = worker }
        worker.start()
    }

    override fun stop() {
        val detachedTrack: AudioTrack?
        val worker: Thread?
        synchronized(lock) {
            stopped = true
            activePlaying = false
            detachedTrack = activeTrack
            activeTrack = null
            worker = playThread
            playThread = null
        }
        // Pause/flush/stop unblocks WRITE_BLOCKING immediately; the worker thread owns track.release()
        // so native AudioTrack is never freed while write() is still unwinding.
        detachedTrack?.let {
            runCatching { it.pause() }
            runCatching { it.flush() }
            runCatching { it.stop() }
        }
        if (worker != null && worker !== Thread.currentThread()) {
            runCatching { worker.join(400L) }
        }
    }

    override val isPlaying: Boolean
        get() = synchronized(lock) { activePlaying }
}

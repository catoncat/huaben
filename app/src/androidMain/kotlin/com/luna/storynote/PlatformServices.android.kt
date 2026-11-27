package com.luna.storynote

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.FileProvider
import com.luna.storynote.audio.FrontierProtocol
import com.luna.storynote.audio.PcmResampler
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
    private var pendingUtterance: String? = null

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.CHINA)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.CHINESE)
                }
                tts?.setSpeechRate(0.86f)
                val queued = synchronized(ttsLock) {
                    ttsReady = true
                    val q = pendingUtterance
                    pendingUtterance = null
                    q
                }
                if (!queued.isNullOrBlank()) {
                    tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "word_tts")
                }
            }
        }
    }

    override fun createPcmMic(): PlatformPcmMic = AndroidPcmMic(appContext)

    override fun createAudioPlayer(): PlatformAudioPlayer = AndroidClipPlayer(appContext.cacheDir)

    override fun speakStandardWord(word: String) {
        if (word.isBlank()) return
        synchronized(ttsLock) {
            if (ttsReady) {
                tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word_tts")
            } else {
                pendingUtterance = word
            }
        }
    }

    override fun stopSpeaking() {
        synchronized(ttsLock) {
            pendingUtterance = null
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

private class AndroidPcmMic(
    private val appContext: Context,
) : PlatformPcmMic {
    private data class CaptureProfile(val audioSource: Int, val sampleRate: Int, val label: String)
    private data class OpenedCandidate(val record: AudioRecord, val profile: CaptureProfile, val index: Int, val chunkBytes: Int)

    private val candidates = listOf(
        CaptureProfile(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, "VOICE_RECOGNITION@16k"),
        CaptureProfile(MediaRecorder.AudioSource.VOICE_RECOGNITION, 48000, "VOICE_RECOGNITION@48k"),
        CaptureProfile(MediaRecorder.AudioSource.VOICE_RECOGNITION, 44100, "VOICE_RECOGNITION@44.1k"),
        CaptureProfile(MediaRecorder.AudioSource.MIC, 16000, "MIC@16k"),
        CaptureProfile(MediaRecorder.AudioSource.MIC, 48000, "MIC@48k"),
        CaptureProfile(MediaRecorder.AudioSource.DEFAULT, 16000, "DEFAULT@16k"),
        CaptureProfile(MediaRecorder.AudioSource.DEFAULT, 44100, "DEFAULT@44.1k"),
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

        fun tryHotSwitch(): Boolean {
            val next = openNextCandidate(current.index + 1, StringBuilder()) ?: return false
            val prev = current.record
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
                        if (!seenNonZero && now - candidateStartMs >= 900L && current.index + 1 < candidates.size && tryHotSwitch()) continue
                        if (now - zeroReadStartMs >= 2500L && current.index + 1 >= candidates.size) {
                            reportError("麦克风采集失败（${current.profile.label}:持续无数据），请检查是否被其他应用占用")
                            break
                        }
                        Thread.sleep(10L)
                    }
                    else -> {
                        zeroReadStartMs = 0L
                        readBytes += n
                        if (!seenNonZero && hasNonZeroSample(buf, n)) seenNonZero = true
                        val thresholdBytes = (current.profile.sampleRate.toLong() * 2L * 900L) / 1000L
                        if (!seenNonZero && current.index + 1 < candidates.size &&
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
                    releaseQuietly(record); lastError.setLength(0); lastError.append("${profile.label}:初始化失败"); continue
                }
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    releaseQuietly(record); lastError.setLength(0); lastError.append("${profile.label}:未进入录音状态"); continue
                }
                return OpenedCandidate(record, profile, i, chunkBytes)
            } catch (t: Throwable) {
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

    private fun readErrorLabel(code: Int): String = when (code) {
        AudioRecord.ERROR_INVALID_OPERATION -> "ERROR_INVALID_OPERATION"
        AudioRecord.ERROR_BAD_VALUE -> "ERROR_BAD_VALUE"
        AudioRecord.ERROR_DEAD_OBJECT -> "ERROR_DEAD_OBJECT"
        else -> "ERROR($code)"
    }
}

private class AndroidClipPlayer(
    private val cacheDir: File,
) : PlatformAudioPlayer {
    private val lock = Any()

    @Volatile
    private var mp: MediaPlayer? = null

    @Volatile
    private var tempSliceFile: File? = null

    @Volatile
    private var stopped = false

    @Volatile
    private var activePlaying = false

    override fun playRange(wavFile: File, startMs: Long, endMs: Long, onCompleted: () -> Unit) {
        stop()
        if (!wavFile.isFile || !wavFile.canRead() || wavFile.length() <= 44L) {
            return
        }
        stopped = false
        val completedFired = AtomicBoolean(false)

        val playFile: File
        var createdTemp: File? = null
        if (startMs > 0L || endMs > 0L) {
            val playDir = File(cacheDir, "playback_slices").apply { mkdirs() }
            val tmp = File(playDir, "slice_${System.nanoTime()}.wav")
            val durMs = try {
                WavAudioFiles.sliceWavToFile(wavFile, tmp, startMs, endMs)
            } catch (_: Throwable) {
                0L
            }
            if (durMs <= 20L || !tmp.isFile || tmp.length() <= 44L) {
                tmp.delete()
                if (startMs <= 0L) {
                    playFile = wavFile
                } else {
                    if (completedFired.compareAndSet(false, true)) onCompleted()
                    return
                }
            } else {
                createdTemp = tmp
                playFile = tmp
            }
        } else {
            playFile = wavFile
        }

        var player: MediaPlayer? = null
        try {
            val created = MediaPlayer()
            player = created
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            created.setDataSource(playFile.absolutePath)
            created.prepare()
            created.setOnCompletionListener { finished ->
                var fileToDelete: File? = null
                synchronized(lock) {
                    if (mp === finished) {
                        mp = null
                        activePlaying = false
                        fileToDelete = tempSliceFile
                        tempSliceFile = null
                    }
                }
                try { finished.release() } catch (_: Exception) {}
                fileToDelete?.delete()
                if (!stopped && completedFired.compareAndSet(false, true)) {
                    onCompleted()
                }
            }
            created.setOnErrorListener { failedPlayer, _, _ ->
                var fileToDelete: File? = null
                synchronized(lock) {
                    if (mp === failedPlayer) {
                        mp = null
                        activePlaying = false
                        fileToDelete = tempSliceFile
                        tempSliceFile = null
                    }
                }
                try { failedPlayer.release() } catch (_: Exception) {}
                fileToDelete?.delete()
                if (!stopped && completedFired.compareAndSet(false, true)) {
                    onCompleted()
                }
                true
            }
            synchronized(lock) {
                if (stopped) {
                    try { created.release() } catch (_: Exception) {}
                    createdTemp?.delete()
                    return
                }
                mp = created
                tempSliceFile = createdTemp
                activePlaying = true
            }
            created.start()
        } catch (_: Throwable) {
            synchronized(lock) {
                if (mp === player) mp = null
                activePlaying = false
            }
            try { player?.release() } catch (_: Exception) {}
            createdTemp?.delete()
            stop()
        }
    }

    override fun stop() {
        var detachedPlayer: MediaPlayer?
        var fileToDelete: File?
        synchronized(lock) {
            stopped = true
            activePlaying = false
            detachedPlayer = mp
            mp = null
            fileToDelete = tempSliceFile
            tempSliceFile = null
        }
        detachedPlayer?.let {
            try { if (it.isPlaying) it.stop() } catch (_: Exception) {}
            try { it.release() } catch (_: Exception) {}
        }
        fileToDelete?.delete()
    }

    override val isPlaying: Boolean
        get() = synchronized(lock) {
            activePlaying || (try { mp?.isPlaying == true } catch (_: Exception) { false })
        }
}

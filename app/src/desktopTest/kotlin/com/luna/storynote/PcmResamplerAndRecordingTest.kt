package com.luna.storynote

import com.luna.storynote.audio.DoubaoAuthRepository
import com.luna.storynote.audio.MicRecordingCoordinator
import com.luna.storynote.audio.PcmResampler
import com.luna.storynote.audio.TranscriptUtils
import com.luna.storynote.audio.UtteranceStreamRecorder
import com.luna.storynote.audio.WavFileStreamWriter
import com.luna.storynote.model.AiGatewayConfig
import com.luna.storynote.model.MicIntent
import com.luna.storynote.storage.StoryBookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

class PcmResamplerAndRecordingTest {

    private fun synthesizeSinePcm(
        sampleRate: Int,
        durationMs: Int,
        freqHz: Double = 440.0,
        amplitude: Double = 0.5,
    ): ByteArray {
        val sampleCount = (sampleRate * durationMs) / 1000
        val out = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * 32767.0)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun decodeSamples(pcm: ByteArray): IntArray {
        val count = pcm.size / 2
        return IntArray(count) { idx ->
            val lo = pcm[idx * 2].toInt() and 0xFF
            val hi = pcm[idx * 2 + 1].toInt()
            (hi shl 8) or lo
        }
    }

    private fun countZeroCrossings(samples: IntArray): Int {
        var count = 0
        for (i in 1 until samples.size) {
            if ((samples[i - 1] < 0 && samples[i] >= 0) || (samples[i - 1] >= 0 && samples[i] < 0)) {
                count++
            }
        }
        return count
    }

    @Test
    fun resampleMono16PassthroughZeroCopyAndSlice() {
        val pcm16k = synthesizeSinePcm(sampleRate = 16000, durationMs = 40)
        val sameRef = PcmResampler.resampleMono16(pcm16k, pcm16k.size, 16000, 16000)
        assertSame("Expected zero-copy when full length matches 16kHz", pcm16k, sameRef)

        val sliced = PcmResampler.resampleMono16(pcm16k, 320, 16000, 16000)
        assertEquals(320, sliced.size)
        assertArrayEquals(pcm16k.copyOf(320), sliced)

        assertEquals(0, PcmResampler.resampleMono16(pcm16k, 0, 16000, 16000).size)
        assertEquals(0, PcmResampler.resampleMono16(ByteArray(0), 10, 48000, 16000).size)
    }

    @Test
    fun resampleMono16From48kTo16kPreservesToneAndLength() {
        val pcm48k = synthesizeSinePcm(sampleRate = 48000, durationMs = 100, freqHz = 440.0, amplitude = 0.5)
        val resampled = PcmResampler.resampleMono16(pcm48k, pcm48k.size, 48000, 16000)

        assertEquals(1600 * 2, resampled.size)
        val srcRms = WavFileStreamWriter.computeNormalizedRms(pcm48k, pcm48k.size)
        val dstRms = WavFileStreamWriter.computeNormalizedRms(resampled, resampled.size)
        assertTrue("Expected RMS preserved ($srcRms vs $dstRms)", abs(srcRms - dstRms) < 0.02f)

        val crossings = countZeroCrossings(decodeSamples(resampled))
        // 440Hz * 0.1s = 44 cycles -> ~88 zero crossings
        assertTrue("Expected ~88 zero crossings, got $crossings", crossings in 84..92)
    }

    @Test
    fun resampleMono16From44100To16kContinuousAcross40msChunks() {
        val pcm44k = synthesizeSinePcm(sampleRate = 44100, durationMs = 200, freqHz = 440.0, amplitude = 0.45)
        val chunkBytes = (44100 / 25) * 2 // 3528 bytes = 40ms exact
        val stitched = ByteArrayOutputStream()
        var off = 0
        while (off + chunkBytes <= pcm44k.size) {
            val chunk = pcm44k.copyOfRange(off, off + chunkBytes)
            val r = PcmResampler.resampleMono16(chunk, chunk.size, 44100, 16000)
            assertEquals(640 * 2, r.size) // exact 40ms @ 16kHz
            stitched.write(r)
            off += chunkBytes
        }

        val combined = stitched.toByteArray()
        assertEquals(3200 * 2, combined.size)
        val samples = decodeSamples(combined)
        val srcRms = WavFileStreamWriter.computeNormalizedRms(pcm44k, pcm44k.size)
        val dstRms = WavFileStreamWriter.computeNormalizedRms(combined, combined.size)
        assertTrue("Expected RMS preserved ($srcRms vs $dstRms)", abs(srcRms - dstRms) < 0.02f)

        // Verify smooth continuity across chunk boundaries (max step of 440Hz @ 16kHz amp 0.45 is ~2550)
        var maxDelta = 0
        for (i in 1 until samples.size) {
            val d = abs(samples[i] - samples[i - 1])
            if (d > maxDelta) maxDelta = d
        }
        assertTrue("Expected no clicks/discontinuities across 44.1k->16k chunks, maxDelta=$maxDelta", maxDelta < 3200)
    }

    @Test
    fun rmsToVisualLevelNoiseFloorMonotonicityAndSmoothing() {
        assertEquals(0f, PcmResampler.rmsToVisualLevel(0f), 0.0001f)
        assertEquals(0f, PcmResampler.rmsToVisualLevel(-0.2f), 0.0001f)
        assertEquals(0f, PcmResampler.rmsToVisualLevel(Float.NaN), 0.0001f)
        assertEquals(0f, PcmResampler.rmsToVisualLevel(0.001f), 0.0001f)
        assertEquals(0f, PcmResampler.rmsToVisualLevel(0.0039f), 0.0001f)

        val rmsMinus30Db = 10.0.pow(-30.0 / 20.0).toFloat() // ~0.0316
        val rmsMinus20Db = 10.0.pow(-20.0 / 20.0).toFloat() // 0.10
        val rmsMinus10Db = 10.0.pow(-10.0 / 20.0).toFloat() // ~0.316
        val rmsLoud = 0.65f

        val vSoft = PcmResampler.rmsToVisualLevel(0.01f)
        val v30 = PcmResampler.rmsToVisualLevel(rmsMinus30Db)
        val v20 = PcmResampler.rmsToVisualLevel(rmsMinus20Db)
        val v10 = PcmResampler.rmsToVisualLevel(rmsMinus10Db)
        val vLoud = PcmResampler.rmsToVisualLevel(rmsLoud)

        assertTrue("Soft voice ($vSoft) should be > 0", vSoft > 0f)
        assertTrue("-30 dBFS ($v30) should map into 0.30..0.95", v30 in 0.30f..0.95f)
        assertTrue("-20 dBFS ($v20) should map into 0.30..0.95", v20 in 0.30f..0.95f)
        assertTrue("-10 dBFS ($v10) should map into 0.30..0.95", v10 in 0.30f..0.95f)
        assertEquals(1.0f, vLoud, 0.0001f)
        assertTrue("Levels must increase monotonically", vSoft < v30 && v30 < v20 && v20 < v10 && v10 <= vLoud)

        // Fast attack, smooth decay cleanly reaching 0f
        var env = 0f
        env = PcmResampler.smoothVoiceEnergy(env, 0.8f)
        assertTrue("Fast attack expected (> 0.5), got $env", env > 0.5f)
        for (step in 0 until 20) {
            env = PcmResampler.smoothVoiceEnergy(env, 0f)
        }
        assertEquals("Decay on silence must cleanly reach 0f", 0f, env, 0.0001f)
    }

    @Test
    fun utteranceStreamRecorderSurfacesAsrConnectionFailureAndThrottles() {
        val tmp = createTempDirectory("asr-err-test-").toFile()
        try {
            val authCache = File(tmp, "doubao_auth.json")
            writeValidAuthCache(authCache)

            val mockClient = OkHttpClient.Builder()
                .addInterceptor(
                    Interceptor { chain ->
                        val url = chain.request().url.toString()
                        when {
                            url.contains("device_register") -> jsonResponse(
                                chain.request(),
                                """{"device_id_str":"1234567890"}""",
                            )
                            url.contains("settings/v3") -> jsonResponse(
                                chain.request(),
                                """{"data":{"settings":{"asr_config":{"app_key":"test_app_key"}}}}""",
                            )
                            else -> throw IOException("simulated ws unreachable")
                        }
                    },
                )
                .build()

            val authRepo = DoubaoAuthRepository(authCache, mockClient)
            val errors = CopyOnWriteArrayList<String>()
            val firstErrorLatch = CountDownLatch(1)

            val recorder = UtteranceStreamRecorder(
                authRepo = authRepo,
                httpClient = mockClient,
                newTakeWavFile = { id -> File(tmp, "$id.wav") },
                onLiveDraft = { _, _ -> },
                onUtteranceCommitted = {},
                onError = { err ->
                    errors.add(err)
                    firstErrorLatch.countDown()
                },
                noPcmTimeoutMs = 10_000L,
                silentTimeoutMs = 10_000L,
                connectTimeoutMs = 1500L,
            )

            try {
                val tone = synthesizeSinePcm(sampleRate = 16000, durationMs = 80, amplitude = 0.25)
                recorder.pushMicPcm(tone, tone.size)
                assertTrue("Expected ASR failure error callback", firstErrorLatch.await(4, TimeUnit.SECONDS))

                // Push more audio to verify error throttling (should not spam repeated ASR connect errors)
                Thread.sleep(500L)
                recorder.pushMicPcm(tone, tone.size)
                Thread.sleep(450L)

                assertEquals("Expected throttled single ASR error, got: $errors", 1, errors.size)
                assertTrue(
                    "Expected real failure detail in error message, got: ${errors[0]}",
                    errors[0].contains("simulated ws unreachable") || errors[0].contains("语音"),
                )
            } finally {
                recorder.cancel()
            }
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun utteranceStreamRecorderDetectsNoPcmAndSilentPcm() {
        val tmp = createTempDirectory("asr-silence-test-").toFile()
        try {
            val authCache = File(tmp, "doubao_auth.json")
            writeValidAuthCache(authCache)
            val offlineClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { throw IOException("offline") })
                .build()
            val authRepo = DoubaoAuthRepository(authCache, offlineClient)

            // Case 1: 0 bytes PCM -> "麦克风没有声音输入"
            val noPcmErrors = CopyOnWriteArrayList<String>()
            val noPcmLatch = CountDownLatch(1)
            val recNoPcm = UtteranceStreamRecorder(
                authRepo = authRepo,
                httpClient = offlineClient,
                newTakeWavFile = { id -> File(tmp, "$id.wav") },
                onLiveDraft = { _, _ -> },
                onUtteranceCommitted = {},
                onError = { err ->
                    noPcmErrors.add(err)
                    if (err == "麦克风没有声音输入") noPcmLatch.countDown()
                },
                noPcmTimeoutMs = 200L,
                silentTimeoutMs = 5000L,
                connectTimeoutMs = 500L,
            )
            try {
                assertTrue("Expected no-PCM hint", noPcmLatch.await(3, TimeUnit.SECONDS))
                assertTrue(noPcmErrors.contains("麦克风没有声音输入"))
            } finally {
                recNoPcm.cancel()
            }

            // Case 2: All-zero PCM past silent timeout -> "没听到声音，靠近麦克风试试"
            val silentErrors = CopyOnWriteArrayList<String>()
            val silentLatch = CountDownLatch(1)
            val recSilent = UtteranceStreamRecorder(
                authRepo = authRepo,
                httpClient = offlineClient,
                newTakeWavFile = { id -> File(tmp, "$id.wav") },
                onLiveDraft = { _, _ -> },
                onUtteranceCommitted = {},
                onError = { err ->
                    silentErrors.add(err)
                    if (err == "没听到声音，靠近麦克风试试") silentLatch.countDown()
                },
                noPcmTimeoutMs = 5000L,
                silentTimeoutMs = 220L,
                connectTimeoutMs = 500L,
            )
            try {
                val zeros = ByteArray(1280)
                recSilent.pushMicPcm(zeros, zeros.size)
                Thread.sleep(260L)
                recSilent.pushMicPcm(zeros, zeros.size)
                assertTrue("Expected silent-PCM hint", silentLatch.await(2, TimeUnit.SECONDS))
                assertEquals(1, silentErrors.count { it == "没听到声音，靠近麦克风试试" })
            } finally {
                recSilent.cancel()
            }
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun micRecordingCoordinatorPropagatesMicErrorAndNormalizesEnergy() {
        val tmp = createTempDirectory("mic-coord-test-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val authCache = File(tmp, "doubao_auth.json")
            writeValidAuthCache(authCache)
            val offlineClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { throw IOException("offline") })
                .build()

            lateinit var emitChunk: (ByteArray, Int) -> Unit
            lateinit var emitMicError: (String) -> Unit
            var micStopped = false

            val fakeMic = object : PlatformPcmMic {
                override fun start(onPcmChunk: (bytes: ByteArray, length: Int) -> Unit) = start(onPcmChunk) {}
                override fun start(
                    onPcmChunk: (bytes: ByteArray, length: Int) -> Unit,
                    onError: (String) -> Unit,
                ) {
                    emitChunk = onPcmChunk
                    emitMicError = onError
                }

                override fun stop() {
                    micStopped = true
                }
            }

            val env = object : PlatformEnvironment {
                override val storageRoot: File = File(tmp, "storage").apply { mkdirs() }
                override val authCacheFile: File = authCache
                override val privateConfigDir: File = File(tmp, "cfg").apply { mkdirs() }
                override fun createPcmMic(): PlatformPcmMic = fakeMic
                override fun createAudioPlayer(): PlatformAudioPlayer = throw UnsupportedOperationException()
                override fun speakStandardWord(word: String) = Unit
                override fun stopSpeaking() = Unit
                override fun loadDefaultAiConfig(): AiGatewayConfig = AiGatewayConfig()
                override fun openStrokeAssetStream(): InputStream? = null
                override fun setKeepScreenAwake(keepAwake: Boolean) = Unit
            }

            val repo = StoryBookRepository(env.storageRoot)
            val book = repo.createBlankBook()
            val energies = Collections.synchronizedList(mutableListOf<Float>())
            val errors = CopyOnWriteArrayList<String>()
            val energyLatch = CountDownLatch(1)
            val errLatch = CountDownLatch(1)
            val clearedLatch = CountDownLatch(1)

            val coordinator = MicRecordingCoordinator(
                env = env,
                authRepo = DoubaoAuthRepository(authCache, offlineClient),
                httpClient = offlineClient,
                repo = repo,
                scope = scope,
                ensureMicPermission = null,
                onStateStarted = {},
                onLiveDraft = { _, level ->
                    energies.add(level)
                    if (level > 0.35f) energyLatch.countDown()
                },
                onUtteranceCommitted = { _, _, _ -> },
                onRecordingCleared = { clearedLatch.countDown() },
                onError = { err ->
                    errors.add(err)
                    if (err.contains("麦克风采集失败")) errLatch.countDown()
                },
            )

            coordinator.startWithIntent(book.id, MicIntent.WriteAtCursor)
            val loudTone = synthesizeSinePcm(sampleRate = 16000, durationMs = 40, amplitude = 0.25)
            emitChunk(loudTone, loudTone.size)
            assertTrue("Expected visual energy > 0.35 for speech tone, got $energies", energyLatch.await(2, TimeUnit.SECONDS))

            emitMicError("麦克风采集失败（ERROR_DEAD_OBJECT），请检查是否被其他应用占用")
            assertTrue("Expected mic hardware error surfaced", errLatch.await(2, TimeUnit.SECONDS))
            assertTrue("Expected recording cleared on fatal mic error", clearedLatch.await(2, TimeUnit.SECONDS))
            Thread.sleep(100L)
            assertTrue("Expected mic.stop() called", micStopped)
            assertFalse(errors.isEmpty())
        } finally {
            scope.cancel()
            tmp.deleteRecursively()
        }
    }

    @Test
    fun trimAndNormalizePreservesSoftTabletSpeechAndSplitsBatchWithoutZeroSlices() {
        // 3s soft voice (peak ~240, previously destroyed by hardcoded peakThreshold=340 -> 240ms stub!)
        val softSpeech = synthesizeSinePcm(sampleRate = 16000, durationMs = 3000, amplitude = 240.0 / 32767.0)
        val quietLead = synthesizeSinePcm(sampleRate = 16000, durationMs = 800, amplitude = 50.0 / 32767.0)
        val combined = ByteArray(quietLead.size + softSpeech.size + quietLead.size)
        System.arraycopy(quietLead, 0, combined, 0, quietLead.size)
        System.arraycopy(softSpeech, 0, combined, quietLead.size, softSpeech.size)
        System.arraycopy(quietLead, 0, combined, quietLead.size + softSpeech.size, quietLead.size)

        val trimmed = TranscriptUtils.trimSilenceEdges(combined, expectedMinMs = 1500L)
        val trimmedMs = (trimmed.size.toLong() * 1000L) / (16000L * 2L)
        assertTrue("Soft speech must not be trimmed to a 240ms stub, got ${trimmedMs}ms", trimmedMs >= 2800L)

        val normalized = TranscriptUtils.normalizeQuietSpeech(trimmed)
        val boostedPeak = TranscriptUtils.framePeak(normalized)
        assertTrue("Soft clear speech should be boosted to audible level, got peak=$boostedPeak", boostedPeak >= 1000)

        // Batch of 3 simultaneously finalized utterances must each receive a proportional non-empty audio slice
        val batch = TranscriptUtils.splitPcmForUtteranceBatch(
            windowPcm = combined,
            texts = listOf("一个小客人。", "他的名字叫恐龙先生，", "还有一条尾巴。"),
        )
        assertEquals(3, batch.size)
        assertTrue("Every utterance in batch must receive > 600ms audio", batch.all { it.size > 16000 * 2 * 600 / 1000 })
    }

    private fun writeValidAuthCache(file: File) {
        val obj = JSONObject()
            .put("version", 1)
            .put("device_id", "1234567890")
            .put("cdid", "test-cdid-1234")
            .put("app_key", "test-app-key")
            .put("updated_at_ms", System.currentTimeMillis())
        file.writeText(obj.toString(), Charsets.UTF_8)
    }

    private fun jsonResponse(request: okhttp3.Request, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}

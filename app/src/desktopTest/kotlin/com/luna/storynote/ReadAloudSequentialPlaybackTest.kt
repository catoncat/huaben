package com.luna.storynote

import com.luna.storynote.audio.AudioPlaybackCoordinator
import com.luna.storynote.audio.WavFileStreamWriter
import com.luna.storynote.model.AiGatewayConfig
import com.luna.storynote.model.AudioSpan
import com.luna.storynote.model.AudioTake
import com.luna.storynote.model.Clause
import com.luna.storynote.model.StoryBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.createTempDirectory

/**
 * Read-aloud must play clauses strictly in order and must not advance until the current
 * clause has actually finished (real player callback or real TTS completion callback).
 */
class ReadAloudSequentialPlaybackTest {

    @Test
    fun ttsReadAlongWaitsForEachUtteranceCompletionInOrder() {
        val tmp = createTempDirectory("read-along-tts-test-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val env = FakeEnvironment(tmp)
        try {
            val book = threeClauseBook(tmp, clauses = listOf(
                Clause("c1", "第一句。"),
                Clause("c2", "第二句。"),
                Clause("c3", "第三句。"),
            ))
            val state = PlaybackState()
            val coordinator = coordinator(env, scope, book, state)

            coordinator.playBookFromClauseIndex(book.id, 0)

            awaitUntil("expected the first sentence to be spoken") {
                env.spoken == listOf("第一句。")
            }
            assertTrue("read-along should report full-book playback", state.fullBook.get())
            assertEquals("c1", state.playingClauseId.get())

            // The old implementation advanced from a fixed text-length delay (>= 1300 ms here).
            // Without the TTS completion callback nothing may advance.
            Thread.sleep(1_500L)
            assertEquals("must not advance before TTS completion", listOf("第一句。"), env.spoken)
            assertEquals("c1", state.playingClauseId.get())

            assertTrue("fake TTS should have a pending completion callback", env.completeTts())
            awaitUntil("expected the second sentence after the first one completed") {
                env.spoken == listOf("第一句。", "第二句。")
            }
            assertEquals("c2", state.playingClauseId.get())

            Thread.sleep(400L)
            assertEquals("must not start the third sentence early", 2, env.spoken.size)

            assertTrue(env.completeTts())
            awaitUntil("expected the third sentence after the second one completed") {
                env.spoken == listOf("第一句。", "第二句。", "第三句。")
            }
            assertEquals("c3", state.playingClauseId.get())

            assertTrue(env.completeTts())
            awaitUntil("read-along should finish after the last sentence completes") {
                !state.fullBook.get()
            }
            assertEquals(listOf("第一句。", "第二句。", "第三句。"), env.spoken)
            assertNull(state.playingClauseId.get())
        } finally {
            scope.cancel()
            tmp.deleteRecursively()
        }
    }

    @Test
    fun audioReadAlongAdvancesOnlyAfterEachPlayerCompletionInOrder() {
        val tmp = createTempDirectory("read-along-audio-test-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val player = FakeAudioPlayer()
        val env = FakeEnvironment(tmp, player)
        try {
            val wav = File(tmp, "book/takes/voice.wav")
            writeToneWav(wav, durationMs = 600)
            val book = threeClauseBook(
                tmp,
                clauses = listOf(
                    Clause("c1", "第一句。", AudioSpan("t1", 0L, 200L)),
                    Clause("c2", "第二句。", AudioSpan("t1", 200L, 400L)),
                    Clause("c3", "第三句。", AudioSpan("t1", 400L, 600L)),
                ),
                takes = listOf(AudioTake("t1", "takes/voice.wav", 600L, 1L)),
            )
            val state = PlaybackState()
            val coordinator = coordinator(env, scope, book, state)

            coordinator.playBookFromClauseIndex(book.id, 0)

            awaitUntil("expected the first audio slice to start") { player.startedRanges.size == 1 }
            assertEquals(listOf(0L to 200L), player.startedRanges)
            assertEquals("c1", state.playingClauseId.get())

            // Each slice is only 200 ms long, but the fake player never reports completion here.
            Thread.sleep(600L)
            assertEquals("must not advance before the player completion callback", 1, player.startedRanges.size)
            assertEquals("c1", state.playingClauseId.get())

            assertTrue(player.completeRange())
            awaitUntil("expected the second audio slice after the first completed") {
                player.startedRanges.size == 2
            }
            assertEquals(listOf(0L to 200L, 200L to 400L), player.startedRanges)
            assertEquals("c2", state.playingClauseId.get())

            assertTrue(player.completeRange())
            awaitUntil("expected the third audio slice after the second completed") {
                player.startedRanges.size == 3
            }
            assertEquals(listOf(0L to 200L, 200L to 400L, 400L to 600L), player.startedRanges)
            assertEquals("c3", state.playingClauseId.get())

            assertTrue(player.completeRange())
            awaitUntil("read-along should finish after the last slice completes") {
                !state.fullBook.get()
            }
            assertNull(state.playingClauseId.get())
            assertEquals("TTS should not be used when every clause has playable audio", emptyList<String>(), env.spoken)
        } finally {
            scope.cancel()
            tmp.deleteRecursively()
        }
    }

    @Test
    fun stopInterruptsReadAlongAndPreventsTheNextSentence() {
        val tmp = createTempDirectory("read-along-stop-test-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val env = FakeEnvironment(tmp)
        try {
            val book = threeClauseBook(tmp, clauses = listOf(
                Clause("c1", "第一句。"),
                Clause("c2", "第二句。"),
                Clause("c3", "第三句。"),
            ))
            val state = PlaybackState()
            val coordinator = coordinator(env, scope, book, state)

            coordinator.playBookFromClauseIndex(book.id, 0)
            awaitUntil("expected the first sentence to be spoken") {
                env.spoken == listOf("第一句。")
            }
            assertTrue(env.completeTts())
            awaitUntil("expected the second sentence to be spoken") {
                env.spoken == listOf("第一句。", "第二句。")
            }

            coordinator.stop()
            assertFalse(state.fullBook.get())
            assertNull(state.playingClauseId.get())

            // The interrupted utterance must not advance playback when its stale callback fires.
            env.completeTts()
            Thread.sleep(500L)
            assertEquals("stop must prevent the third sentence", listOf("第一句。", "第二句。"), env.spoken)
            assertFalse(state.fullBook.get())
        } finally {
            scope.cancel()
            tmp.deleteRecursively()
        }
    }

    @Test
    fun corruptedTinyAudioSpansFallBackToTtsInsteadOfSkipping() {
        val tmp = createTempDirectory("read-along-corrupt-span-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val player = FakeAudioPlayer()
        val env = FakeEnvironment(tmp, player)
        try {
            val wav = File(tmp, "book/takes/voice.wav")
            writeToneWav(wav, durationMs = 3000)
            // Reproduce the exact tablet failure: 9-char Chinese clause squashed into 144ms,
            // and English clause squashed into 43ms — both must fall back to TTS, while the
            // healthy 1800ms clause plays recorded audio.
            val book = threeClauseBook(
                tmp,
                clauses = listOf(
                    Clause("c1", "他的名字叫恐龙先生，", AudioSpan("t1", 0L, 144L)),
                    Clause("c2", "Today is", AudioSpan("t1", 144L, 187L)),
                    Clause("c3", "还有一条尾巴。", AudioSpan("t1", 500L, 2300L)),
                ),
                takes = listOf(AudioTake("t1", "takes/voice.wav", 3000L, 1L)),
            )
            val state = PlaybackState()
            val coordinator = coordinator(env, scope, book, state)

            coordinator.playBookFromClauseIndex(book.id, 0)

            awaitUntil("corrupted 144ms clause should fall back to TTS") {
                env.spoken == listOf("他的名字叫恐龙先生，")
            }
            assertTrue(env.completeTts())

            awaitUntil("corrupted 43ms clause should fall back to TTS") {
                env.spoken == listOf("他的名字叫恐龙先生，", "Today is")
            }
            assertTrue(env.completeTts())

            awaitUntil("healthy 1800ms clause should play real audio") {
                player.startedRanges == listOf(500L to 2300L)
            }
            assertTrue(player.completeRange())

            awaitUntil("read-along should complete cleanly") { !state.fullBook.get() }
        } finally {
            scope.cancel()
            tmp.deleteRecursively()
        }
    }

    private fun coordinator(
        env: FakeEnvironment,
        scope: CoroutineScope,
        book: StoryBook,
        state: PlaybackState,
    ): AudioPlaybackCoordinator = AudioPlaybackCoordinator(
        env = env,
        scope = scope,
        onStateChanged = state::onStateChanged,
        getBookById = { id -> if (id == book.id) book else null },
        isStillFullBookPlaying = { state.fullBook.get() },
        getPlayingClauseId = { state.playingClauseId.get() },
    )

    private fun threeClauseBook(
        root: File,
        clauses: List<Clause>,
        takes: List<AudioTake> = emptyList(),
    ): StoryBook {
        val bookDir = File(root, "book").apply { mkdirs() }
        return StoryBook(
            id = "book_read_aloud",
            bookNumber = 1,
            title = "朗读测试",
            titleAudioFileName = "",
            coverColorIndex = 0,
            emblemIndex = 0,
            clauses = clauses,
            takes = takes,
            createdAtMs = 1L,
            updatedAtMs = 1L,
            bookDir = bookDir,
        )
    }

    private fun writeToneWav(file: File, durationMs: Int) {
        val sampleRate = 16_000
        val samples = sampleRate * durationMs / 1000
        val pcm = ByteArray(samples * 2)
        var i = 0
        while (i + 1 < pcm.size) {
            // 16-bit little-endian square wave, comfortably above the near-silence threshold.
            pcm[i] = 0x40
            pcm[i + 1] = 0x1F
            i += 2
        }
        WavFileStreamWriter(file, sampleRate).let { writer ->
            writer.appendPcm(pcm, pcm.size)
            writer.close()
        }
    }

    private fun awaitUntil(message: String, timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10L)
        }
        assertTrue(message, condition())
    }

    private class PlaybackState {
        val playingClauseId = AtomicReference<String?>(null)
        val fullBook = AtomicBoolean(false)
        val targetPage = AtomicReference<Int?>(null)

        fun onStateChanged(clauseId: String?, isFullBookPlaying: Boolean, page: Int?) {
            playingClauseId.set(clauseId)
            fullBook.set(isFullBookPlaying)
            targetPage.set(page)
        }
    }

    private class FakeAudioPlayer : PlatformAudioPlayer {
        private val lock = Any()
        private val ranges = mutableListOf<Pair<Long, Long>>()
        private var pendingCompletion: (() -> Unit)? = null

        @Volatile
        override var isPlaying: Boolean = false
            private set

        val startedRanges: List<Pair<Long, Long>>
            get() = synchronized(lock) { ranges.toList() }

        override fun playRange(wavFile: File, startMs: Long, endMs: Long, onCompleted: () -> Unit) {
            synchronized(lock) {
                ranges += startMs to endMs
                pendingCompletion = onCompleted
                isPlaying = true
            }
        }

        override fun stop() {
            synchronized(lock) {
                isPlaying = false
                pendingCompletion = null
            }
        }

        fun completeRange(): Boolean {
            val callback = synchronized(lock) {
                val pending = pendingCompletion
                pendingCompletion = null
                isPlaying = false
                pending
            } ?: return false
            callback()
            return true
        }
    }

    private class FakeEnvironment(
        private val root: File,
        private val player: PlatformAudioPlayer = FakeAudioPlayer(),
    ) : PlatformEnvironment {
        private val lock = Any()
        private val spokenList = mutableListOf<String>()
        private var pendingTtsCompletion: (() -> Unit)? = null

        var stopSpeakingCount = 0
            private set

        val spoken: List<String>
            get() = synchronized(lock) { spokenList.toList() }

        override val storageRoot: File = root
        override val authCacheFile: File = File(root, "auth.json")
        override val privateConfigDir: File = root

        override fun createPcmMic(): PlatformPcmMic =
            throw UnsupportedOperationException("microphone is not used by read-aloud tests")

        override fun createAudioPlayer(): PlatformAudioPlayer = player

        override fun speakStandardWord(word: String) {
            speakStandardWordAndAwait(word) {}
        }

        override fun speakStandardWordAndAwait(word: String, onCompleted: () -> Unit): Boolean {
            synchronized(lock) {
                spokenList += word
                pendingTtsCompletion = onCompleted
            }
            return true
        }

        override fun stopSpeaking() {
            synchronized(lock) {
                pendingTtsCompletion = null
                stopSpeakingCount += 1
            }
        }

        fun completeTts(): Boolean {
            val callback = synchronized(lock) {
                val pending = pendingTtsCompletion
                pendingTtsCompletion = null
                pending
            } ?: return false
            callback()
            return true
        }

        override fun loadDefaultAiConfig(): AiGatewayConfig = AiGatewayConfig()

        override fun openStrokeAssetStream(): InputStream? = null

        override fun setKeepScreenAwake(keepAwake: Boolean) = Unit
    }
}

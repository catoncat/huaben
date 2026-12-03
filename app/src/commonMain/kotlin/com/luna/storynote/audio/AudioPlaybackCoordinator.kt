package com.luna.storynote.audio

import com.luna.storynote.PlatformAudioPlayer
import com.luna.storynote.PlatformEnvironment
import com.luna.storynote.model.Clause
import com.luna.storynote.model.CollectedWordCard
import com.luna.storynote.model.StoryBook
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class AudioPlaybackCoordinator(
    private val env: PlatformEnvironment,
    private val scope: CoroutineScope,
    private val onStateChanged: (playingClauseId: String?, isFullBookPlaying: Boolean, targetPage: Int?) -> Unit,
    private val getBookById: (String) -> StoryBook?,
    private val isStillFullBookPlaying: () -> Boolean,
    private val getPlayingClauseId: () -> String?,
) {
    @Volatile
    private var audioPlayer: PlatformAudioPlayer? = null
    private val playbackGeneration = AtomicLong(0L)

    @Volatile
    private var readAlongJob: Job? = null

    fun playBookTitleVoice(book: StoryBook) {
        val titleWav = book.titleAudioFile()
        if (titleWav != null && titleWav.isFile && titleWav.canRead() && titleWav.length() > 44L) {
            stop()
            val gen = playbackGeneration.get()
            startRangePlayback(titleWav, 0L, -1L) {
                scope.launch {
                    if (playbackGeneration.get() == gen) stop()
                }
            }
        } else {
            env.speakStandardWord(book.title)
        }
    }

    fun playSingleClause(book: StoryBook, clause: Clause) {
        stop()
        val resolved = book.resolveAudio(clause)
        if (resolved == null) {
            env.speakStandardWord(clause.text)
            return
        }
        val (wav, span) = resolved
        val invalidSpan = span.endMs in 1L..(span.startMs + 5L)
        if (!wav.isFile || !wav.canRead() || wav.length() <= 44L || invalidSpan ||
            WavAudioFiles.isRangeNearSilent(wav, span.startMs, span.endMs)
        ) {
            env.speakStandardWord(clause.text)
            return
        }
        val gen = playbackGeneration.get()
        onStateChanged(clause.id, false, null)
        val started = startRangePlayback(wav, span.startMs, span.endMs) {
            scope.launch {
                if (playbackGeneration.get() == gen &&
                    getPlayingClauseId() == clause.id &&
                    !isStillFullBookPlaying()
                ) {
                    stop()
                }
            }
        }
        if (!started) {
            env.speakStandardWord(clause.text)
        }
    }

    fun playBookFromClauseIndex(bookId: String, index: Int) {
        val book = getBookById(bookId) ?: run {
            stop()
            return
        }
        if (index !in book.clauses.indices) {
            stop()
            return
        }

        stop()
        val gen = playbackGeneration.get()
        val firstClause = book.clauses[index]
        onStateChanged(firstClause.id, true, book.pageIndexOfClause(firstClause.id))

        readAlongJob = scope.launch {
            var currentIndex = index
            while (currentIndex < book.clauses.size &&
                playbackGeneration.get() == gen &&
                isStillFullBookPlaying()
            ) {
                val clause = book.clauses[currentIndex]
                // The first clause's playing state was announced synchronously above.
                if (currentIndex != index) {
                    onStateChanged(clause.id, true, book.pageIndexOfClause(clause.id))
                }
                val completed = playClauseAndAwaitCompletion(book, clause, gen)
                if (!completed || playbackGeneration.get() != gen) return@launch
                currentIndex += 1
                if (currentIndex < book.clauses.size) delay(CLAUSE_GAP_MS)
            }
            finishReadAlong(gen)
        }
    }

    /**
     * Plays one clause and suspends until that clause has really finished: either the audio
     * player reports completion, or the platform TTS reports that the utterance finished.
     * Returns false when playback was superseded/stopped while waiting.
     */
    private suspend fun playClauseAndAwaitCompletion(book: StoryBook, clause: Clause, gen: Long): Boolean {
        val resolved = book.resolveAudio(clause)
        if (resolved != null) {
            val (wav, span) = resolved
            val invalidSpan = span.endMs in 1L..(span.startMs + 5L)
            val hasUsableAudio = wav.isFile && wav.canRead() && wav.length() > 44L && !invalidSpan &&
                !WavAudioFiles.isRangeNearSilent(wav, span.startMs, span.endMs)
            if (hasUsableAudio) {
                val completed = CompletableDeferred<Unit>()
                val started = startRangePlayback(
                    wav = wav,
                    startMs = span.startMs,
                    endMs = span.endMs,
                    resetOnFailure = false,
                ) {
                    completed.complete(Unit)
                }
                if (started) {
                    completed.await()
                    return playbackGeneration.get() == gen
                }
            }
        }
        return speakClauseAndAwaitCompletion(clause, gen)
    }

    private suspend fun speakClauseAndAwaitCompletion(clause: Clause, gen: Long): Boolean {
        val completed = CompletableDeferred<Unit>()
        val reportsCompletion = env.speakStandardWordAndAwait(clause.text) {
            completed.complete(Unit)
        }
        if (reportsCompletion) {
            // Wait for the real TTS completion callback instead of guessing from text length.
            completed.await()
        } else {
            // Platform cannot observe TTS progress (e.g. lightweight fakes); use a conservative
            // estimate so the next sentence is not started while this one is still speaking.
            delay(estimatedSpeechDurationMs(clause.text))
        }
        return playbackGeneration.get() == gen
    }

    private fun estimatedSpeechDurationMs(text: String): Long =
        (text.length * 290L).coerceIn(1300L, 5200L)

    private fun finishReadAlong(gen: Long) {
        if (playbackGeneration.get() != gen) return
        readAlongJob = null
        playbackGeneration.incrementAndGet()
        audioPlayer?.stop()
        audioPlayer = null
        env.stopSpeaking()
        onStateChanged(null, false, null)
    }

    fun playCollectedWordExample(card: CollectedWordCard) {
        stop()
        val path = card.takeAudioPath.trim()
        val f = if (path.isNotEmpty()) File(path) else null
        val endMs = if (card.takeEndMs > card.takeStartMs) card.takeEndMs else -1L
        val invalidSpan = card.takeEndMs in 1L..(card.takeStartMs + 5L)
        if (f == null || !f.isFile || !f.canRead() || f.length() <= 44L || invalidSpan ||
            WavAudioFiles.isRangeNearSilent(f, card.takeStartMs, endMs)
        ) {
            env.speakStandardWord(card.word)
            return
        }
        val gen = playbackGeneration.get()
        val started = startRangePlayback(f, card.takeStartMs, endMs) {
            scope.launch {
                if (playbackGeneration.get() == gen) stop()
            }
        }
        if (!started) {
            env.speakStandardWord(card.word)
        }
    }

    fun playWavRange(wavFile: File, startMs: Long, endMs: Long) {
        stop()
        val gen = playbackGeneration.get()
        startRangePlayback(wavFile, startMs, endMs) {
            scope.launch {
                if (playbackGeneration.get() == gen) stop()
            }
        }
    }

    fun stop() {
        readAlongJob?.cancel()
        readAlongJob = null
        playbackGeneration.incrementAndGet()
        audioPlayer?.stop()
        audioPlayer = null
        env.stopSpeaking()
        onStateChanged(null, false, null)
    }

    private fun startRangePlayback(
        wav: File,
        startMs: Long,
        endMs: Long,
        resetOnFailure: Boolean = true,
        onCompleted: () -> Unit,
    ): Boolean {
        if (!wav.isFile || !wav.canRead() || wav.length() <= 44L) {
            if (resetOnFailure) stop()
            return false
        }
        val completed = AtomicBoolean(false)
        var player: PlatformAudioPlayer? = null
        return try {
            val created = env.createAudioPlayer()
            player = created
            audioPlayer = created
            created.playRange(wav, startMs, endMs) {
                if (completed.compareAndSet(false, true)) {
                    onCompleted()
                }
            }
            if (!created.isPlaying && !completed.get()) {
                if (resetOnFailure) {
                    stop()
                } else {
                    created.stop()
                    if (audioPlayer === created) audioPlayer = null
                }
                false
            } else {
                true
            }
        } catch (_: Throwable) {
            if (resetOnFailure) {
                stop()
            } else {
                player?.stop()
                if (audioPlayer === player) audioPlayer = null
            }
            false
        }
    }

    private companion object {
        const val CLAUSE_GAP_MS = 180L
    }
}

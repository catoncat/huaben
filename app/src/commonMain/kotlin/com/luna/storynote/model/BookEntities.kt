package com.luna.storynote.model

import com.luna.storynote.literacy.StoryBookFormatter
import java.io.File

data class AudioTake(
    val id: String,
    val wavFileName: String, // relative to bookDir, e.g. "takes/take_abc.wav" or legacy "clips/s_0.wav"
    val durationMs: Long,
    val createdAtEpochMs: Long,
)

data class AudioSpan(
    val takeId: String,
    val startMs: Long,
    val endMs: Long,
)

data class SoftAnnotation(
    val charIndex: Int,
    val length: Int,
    val suggestedWord: String? = null,
    val correctedPinyin: String? = null,
    val reason: String? = null,
)

data class ClausePhraseSpan(
    val startOffset: Int,
    val endOffset: Int,
    val word: String,
)

data class Clause(
    val id: String,
    val text: String,
    val audioSpan: AudioSpan? = null,
    val paragraphBreakAfter: Boolean = false,
    val softAnnotations: List<SoftAnnotation> = emptyList(),
    val contextualPhrases: List<ClausePhraseSpan> = emptyList(),
) {
    val durationMs: Long
        get() = audioSpan?.let { (it.endMs - it.startMs).coerceAtLeast(0L) } ?: 0L

    val durationSec: Double
        get() = durationMs / 1000.0
}

typealias SentenceClip = Clause

data class StoryParagraphGroup(
    val clauses: List<Clause>,
) {
    val sentences: List<Clause>
        get() = clauses
}

/**
 * 逻辑场景分段参数（用于确定性地把长故事划分为配图场景节 `pageIndex = 0, 1, 2...`，
 * 保证横竖屏切换或续写时既有插图挂载位置稳定）。阅读界面本身采用全屏连续纵向滚动，不再做视觉硬分页。
 */
object BookPageLayout {
    @Volatile
    var charsPerLine: Int = 22

    @Volatile
    var linesPerPage: Int = 4

    /** 首页场景预留开头标题权重，保证第 1 节节奏紧凑。 */
    @Volatile
    var firstPageLinePenalty: Int = 2
}

data class BookPage(
    val pageIndex: Int, // 0-based
    val paragraphs: List<StoryParagraphGroup>,
) {
    val clauseIds: List<String>
        get() = paragraphs.flatMap { g -> g.clauses.map { it.id } }

    val sentenceIds: List<String>
        get() = clauseIds
}

data class BookIllustration(
    val id: String,
    val pageIndex: Int,
    val imageFileName: String, // relative to bookDir, e.g. "illustrations/p0_v1.png"
    val promptUsed: String,
    val createdAtEpochMs: Long,
)

data class TimeMachineSnapshot(
    val id: String,
    val bookId: String,
    val timestampEpochMs: Long,
    val actionLabel: String,
    val toolName: String,
    val clauses: List<Clause>,
    val takes: List<AudioTake>,
    val illustrations: List<BookIllustration>,
    val activeIllustrationIds: Map<Int, String>,
    val changeSummary: String = "",
    val focusClauseId: String? = null,
)

data class BookBible(
    val bookId: String,
    val protagonistTraits: List<String> = emptyList(),
    val keyScenesAndProps: List<String> = emptyList(),
    val plotSummary: String = "",
    val updatedAtEpochMs: Long = 0L,
)

data class StoryBook(
    val id: String,
    val bookNumber: Int,
    val title: String,
    val titleAudioFileName: String,
    val coverColorIndex: Int,
    val emblemIndex: Int,
    val clauses: List<Clause>,
    val takes: List<AudioTake> = emptyList(),
    val illustrations: List<BookIllustration> = emptyList(),
    val activeIllustrationIds: Map<Int, String> = emptyMap(),
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val bookDir: File,
    val artStyleId: String = IllustrationStyle.WATERCOLOR.id,
) {
    val artStyle: IllustrationStyle
        get() = IllustrationStyle.fromId(artStyleId)

    val sentences: List<Clause>
        get() = clauses

    val totalDurationSec: Double
        get() = clauses.sumOf { it.durationSec }

    val totalChars: Int
        get() = clauses.sumOf { c -> c.text.count { StoryBookFormatter.isCjk(it) } }

    fun takeById(takeId: String): AudioTake? =
        takes.firstOrNull { it.id == takeId }

    fun takeWavFile(takeId: String): File? {
        val take = takeById(takeId) ?: return null
        if (take.wavFileName.isBlank()) return null
        val f = File(bookDir, take.wavFileName)
        return if (f.isFile) f else null
    }

    fun resolveAudio(clause: Clause): Pair<File, AudioSpan>? {
        val span = clause.audioSpan ?: return null
        val file = takeWavFile(span.takeId) ?: return null
        return file to span
    }

    fun audioFileFor(clause: Clause): File? =
        resolveAudio(clause)?.first

    fun titleAudioFile(): File? {
        if (titleAudioFileName.isBlank()) return null
        val f = File(bookDir, titleAudioFileName)
        return if (f.isFile) f else null
    }

    fun activeIllustrationFor(pageIndex: Int): BookIllustration? {
        if (activeIllustrationIds.containsKey(pageIndex)) {
            val activeId = activeIllustrationIds[pageIndex].orEmpty()
            if (activeId.isBlank()) return null
            return illustrations.firstOrNull { it.id == activeId }
        }
        return illustrations.lastOrNull { it.pageIndex == pageIndex }
    }

    fun illustrationFile(illustration: BookIllustration): File? {
        if (illustration.imageFileName.isBlank()) return null
        val f = File(bookDir, illustration.imageFileName)
        return if (f.isFile) f else null
    }

    fun coverIllustrationFile(): File? {
        val page0 = activeIllustrationFor(0) ?: return null
        return illustrationFile(page0)
    }

    /**
     * Deterministically groups `clauses` into breathable Grade-1 short paragraphs and
     * logical illustrated scenes (`pageIndex = 0, 1, 2...`).
     */
    fun paginate(): List<BookPage> = BookPaginator.paginate(this)

    fun pageIndexOfClause(clauseId: String?): Int {
        if (clauseId == null) return (paginate().size - 1).coerceAtLeast(0)
        val pages = paginate()
        val idx = pages.indexOfFirst { p -> p.clauseIds.contains(clauseId) }
        return if (idx >= 0) idx else (pages.size - 1).coerceAtLeast(0)
    }

    fun pageIndexOfSentence(sentenceId: String?): Int = pageIndexOfClause(sentenceId)
}

data class CollectedWordCard(
    val word: String,
    val pinyins: List<String>,
    val bookId: String,
    val clauseId: String,
    val clauseText: String,
    val takeAudioPath: String,
    val takeStartMs: Long = 0L,
    val takeEndMs: Long = 0L,
    val collectedAtMs: Long,
) {
    val sentenceId: String get() = clauseId
    val sentenceText: String get() = clauseText
    val sentenceAudioPath: String get() = takeAudioPath
}

package com.luna.storynote.model

import kotlin.math.ceil

/**
 * Deterministic paragraph & scene grouping for storybooks.
 *
 * In the continuous vertical scroll reader, the full story flows smoothly from top to bottom
 * without brittle viewport-dependent page breaks. Logical scenes ([BookPage]) are still
 * derived deterministically so illustrations (`pageIndex = 0, 1, 2...`), AI scene context,
 * and Time Machine snapshots stay 100% stable across devices, orientations, and edits.
 */
object BookPaginator {
    private val SENTENCE_END_PUNCT = setOf('。', '！', '？', '…', '”', '’', '.', '!', '?')
    private val COMMA_OR_PAUSE_PUNCT = setOf('，', '、', '；', '：', ',')
    private val CJK_WIDE_PUNCT = setOf('，', '。', '！', '？', '、', '；', '：', '“', '”', '‘', '’', '（', '）', '《', '》', '…', '—')
    private val PARAGRAPH_TRANSITIONS = listOf(
        "从前", "有一天", "突然", "忽然", "这时候", "第二天", "后来", "过了一会儿", "最后", "终于", "原来",
    )

    fun groupClausesIntoParagraphs(clauses: List<Clause>): List<StoryParagraphGroup> {
        if (clauses.isEmpty()) return emptyList()
        val paragraphs = mutableListOf<StoryParagraphGroup>()
        val curPara = mutableListOf<Clause>()
        var curParaUnits = 0.0

        for (c in clauses) {
            val prevEndedSentence = curPara.lastOrNull()?.let { endsWithSentencePunct(it.text) } == true
            val startsTransition = PARAGRAPH_TRANSITIONS.any { c.text.trimStart('“', ' ').startsWith(it) }
            if (curPara.isNotEmpty() && prevEndedSentence && startsTransition && curParaUnits >= 16.0) {
                paragraphs.add(StoryParagraphGroup(curPara.toList()))
                curPara.clear()
                curParaUnits = 0.0
            }

            curPara.add(c)
            curParaUnits += visualUnits(c.text)

            val curEndedSentence = endsWithSentencePunct(c.text)
            val shouldBreakPara = (c.paragraphBreakAfter && curEndedSentence) ||
                (curEndedSentence && curParaUnits >= 24.0) ||
                curParaUnits >= 90.0
            if (shouldBreakPara) {
                paragraphs.add(StoryParagraphGroup(curPara.toList()))
                curPara.clear()
                curParaUnits = 0.0
            }
        }
        if (curPara.isNotEmpty()) {
            paragraphs.add(StoryParagraphGroup(curPara.toList()))
        }
        return paragraphs
    }

    fun paginate(book: StoryBook): List<BookPage> {
        if (book.clauses.isEmpty()) {
            return listOf(BookPage(pageIndex = 0, paragraphs = emptyList()))
        }
        val paragraphs = groupClausesIntoParagraphs(book.clauses)
        val pages = mutableListOf<BookPage>()
        val curPageParas = mutableListOf<StoryParagraphGroup>()
        var curPageLines = 0
        val charsPerLine = BookPageLayout.charsPerLine.coerceAtLeast(4)

        fun lineLimit(isFirstPage: Boolean): Int =
            (BookPageLayout.linesPerPage - if (isFirstPage) BookPageLayout.firstPageLinePenalty else 0)
                .coerceAtLeast(1)

        fun flushPage() {
            if (curPageParas.isEmpty()) return
            pages.add(BookPage(pageIndex = pages.size, paragraphs = curPageParas.toList()))
            curPageParas.clear()
            curPageLines = 0
        }

        for (para in paragraphs) {
            var remaining = para.clauses
            while (remaining.isNotEmpty()) {
                val limit = lineLimit(pages.isEmpty())
                val available = limit - curPageLines
                if (available <= 0) {
                    flushPage()
                    continue
                }
                var take = 0
                var takenUnits = 0.0
                var takenLines = 0
                for (clause in remaining) {
                    val candidateUnits = takenUnits + visualUnits(clause.text)
                    val candidateLines = ceilDiv(ceil(candidateUnits).toInt().coerceAtLeast(1), charsPerLine)
                    if (candidateLines > available) break
                    takenUnits = candidateUnits
                    takenLines = candidateLines
                    take += 1
                }
                if (take == 0) {
                    if (curPageParas.isNotEmpty()) {
                        flushPage()
                        continue
                    }
                    take = 1
                    takenLines = ceilDiv(ceil(visualUnits(remaining.first().text)).toInt().coerceAtLeast(1), charsPerLine)
                }
                curPageParas.add(StoryParagraphGroup(remaining.take(take)))
                curPageLines += takenLines
                remaining = remaining.drop(take)
                if (remaining.isNotEmpty()) flushPage()
            }
        }
        flushPage()
        if (pages.isEmpty()) pages.add(BookPage(pageIndex = 0, paragraphs = emptyList()))
        return pages
    }

    private fun ceilDiv(a: Int, b: Int): Int = (a + b - 1) / b

    internal fun visualUnits(text: String): Double {
        var acc = 0.0
        for (ch in text) {
            acc += when {
                ch == ' ' || ch == '\u3000' -> 0.35
                ch.code in 0x4E00..0x9FFF || ch.code in 0x3400..0x4DBF -> 1.0
                ch in CJK_WIDE_PUNCT -> 0.75
                ch.isLetterOrDigit() -> 0.55
                else -> 0.45
            }
        }
        return acc.coerceAtLeast(1.0)
    }

    private fun endsWithSentencePunct(text: String): Boolean {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty()) return false
        val last = trimmed.last()
        if (last in COMMA_OR_PAUSE_PUNCT) return false
        if (last == '”' || last == '’') {
            val prev = trimmed.getOrNull(trimmed.length - 2)
            if (prev != null && prev in COMMA_OR_PAUSE_PUNCT) return false
            return true
        }
        return last in SENTENCE_END_PUNCT
    }
}

package com.luna.storynote.literacy

import com.luna.storynote.model.ClausePhraseSpan

/**
 * Single character cell inside a ruby-annotated unit.
 * Punctuation marks have `pinyin = ""` so their vertical baseline aligns cleanly with Hanzi.
 */
data class RubyCharCell(
    val charText: String,
    val pinyin: String,
    val isHanzi: Boolean,
    val startIndexInSentence: Int = 0,
)

/**
 * Non-breaking visual cluster respecting Chinese GB/T 15834 line-breaking rules (避头尾禁则):
 * opening quotes/brackets stay attached to the following character, and trailing commas/periods/quotes
 * stay attached to the preceding character so punctuation never dangles at the start of a line.
 */
data class RubyCluster(
    val cells: List<RubyCharCell>,
)

object RubyClusterer {
    val OPENING_PUNCT = setOf('“', '‘', '《', '（', '(', '[', '【', '「', '『')
    val TRAILING_PUNCT = setOf(
        '，', '。', '！', '？', '、', '；', '：', '”', '’', '》', '）', ')', ']', '】', '」', '』',
        '…', '—', ',', '.', '!', '?', ';', ':',
    )

    fun annotateAndCluster(text: String): List<RubyCluster> =
        clusterCells(PinyinAnnotator.annotateToCells(text))

    fun clusterCells(cells: List<RubyCharCell>): List<RubyCluster> {
        if (cells.isEmpty()) return emptyList()

        val clusters = mutableListOf<RubyCluster>()
        val pendingLeading = mutableListOf<RubyCharCell>()
        var idx = 0

        while (idx < cells.size) {
            val cell = cells[idx]
            val singleChar = cell.charText.singleOrNull()

            if (!cell.isHanzi && singleChar != null && singleChar in OPENING_PUNCT) {
                pendingLeading.add(cell)
                idx++
                continue
            }

            if (!cell.isHanzi && singleChar != null && singleChar in TRAILING_PUNCT &&
                clusters.isNotEmpty() && pendingLeading.isEmpty()
            ) {
                val prev = clusters.removeAt(clusters.lastIndex)
                clusters.add(RubyCluster(prev.cells + cell))
                idx++
                continue
            }

            val group = ArrayList<RubyCharCell>()
            group.addAll(pendingLeading)
            pendingLeading.clear()
            group.add(cell)
            idx++

            // Attach any immediately following trailing punctuation (`，`, `。`, `。”`, `……`) to this character
            while (idx < cells.size) {
                val next = cells[idx]
                val nextCh = next.charText.singleOrNull()
                if (!next.isHanzi && nextCh != null && nextCh in TRAILING_PUNCT) {
                    group.add(next)
                    idx++
                } else {
                    break
                }
            }
            clusters.add(RubyCluster(group))
        }

        if (pendingLeading.isNotEmpty()) {
            if (clusters.isNotEmpty()) {
                val prev = clusters.removeAt(clusters.lastIndex)
                clusters.add(RubyCluster(prev.cells + pendingLeading))
            } else {
                clusters.add(RubyCluster(pendingLeading.toList()))
            }
        }
        return clusters
    }

    /**
     * Groups punctuation-bound [RubyCluster]s into word-level non-breaking units so multi-character
     * Chinese words (`房间`, `大森林`, `走出`) never wrap mid-word. Contextual phrases take precedence
     * over Jieba; overly long runs (> [maxGroupClusters]) fall back to per-cluster wrapping.
     */
    fun groupClustersByWord(
        text: String,
        clusters: List<RubyCluster>,
        contextualPhrases: List<ClausePhraseSpan> = emptyList(),
        maxGroupClusters: Int = 4,
    ): List<List<RubyCluster>> {
        if (clusters.isEmpty()) return emptyList()
        if (text.isEmpty()) return clusters.map { listOf(it) }

        val lockedRanges = mutableListOf<IntRange>()
        contextualPhrases
            .filter {
                it.startOffset in text.indices && it.endOffset in (it.startOffset + 1)..text.length &&
                    it.endOffset - it.startOffset >= 2 && text.substring(it.startOffset, it.endOffset) == it.word
            }
            .sortedWith(compareBy<ClausePhraseSpan> { it.startOffset }.thenByDescending { it.endOffset - it.startOffset })
            .forEach { span ->
                val candidate = span.startOffset until span.endOffset
                if (lockedRanges.none { it.first <= candidate.last && candidate.first <= it.last }) lockedRanges.add(candidate)
            }

        val jiebaTokens = JiebaWordSegmenter.segment(text)
        val wordRanges = mutableListOf<IntRange>()
        var pos = 0
        while (pos < text.length) {
            val locked = lockedRanges.firstOrNull { it.first == pos }
            if (locked != null) {
                wordRanges.add(locked); pos = locked.last + 1; continue
            }
            val nextLockedStart = lockedRanges.firstOrNull { it.first > pos }?.first ?: text.length
            val bestJieba = jiebaTokens
                .filter { it.startOffset == pos && it.endOffset > pos && it.endOffset <= nextLockedStart }
                .maxByOrNull { it.endOffset }
            val end = bestJieba?.endOffset?.coerceIn(pos + 1, nextLockedStart) ?: (pos + 1)
            wordRanges.add(pos until end)
            pos = end
        }

        val groups = mutableListOf<List<RubyCluster>>()
        var clusterIdx = 0
        for (range in wordRanges) {
            val bucket = mutableListOf<RubyCluster>()
            while (clusterIdx < clusters.size) {
                val anchorIdx = clusterAnchorIndex(clusters[clusterIdx]) ?: break
                when {
                    anchorIdx in range -> { bucket.add(clusters[clusterIdx]); clusterIdx++ }
                    anchorIdx < range.first -> { groups.add(listOf(clusters[clusterIdx])); clusterIdx++ }
                    else -> break
                }
            }
            if (bucket.isNotEmpty()) {
                if (bucket.size > maxGroupClusters) bucket.forEach { groups.add(listOf(it)) } else groups.add(bucket)
            }
        }
        while (clusterIdx < clusters.size) {
            groups.add(listOf(clusters[clusterIdx]))
            clusterIdx++
        }
        return groups
    }

    private fun clusterAnchorIndex(cluster: RubyCluster): Int? =
        cluster.cells.firstOrNull { it.isHanzi }?.startIndexInSentence
            ?: cluster.cells.firstOrNull()?.startIndexInSentence
}

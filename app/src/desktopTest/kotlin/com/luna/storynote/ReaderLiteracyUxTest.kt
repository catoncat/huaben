package com.luna.storynote

import androidx.compose.ui.text.font.FontFamily
import com.luna.storynote.literacy.RubyClusterer
import com.luna.storynote.model.ClausePhraseSpan
import com.luna.storynote.ui.BookPaper
import com.luna.storynote.ui.HighlightSun
import com.luna.storynote.ui.groupClustersByWord
import com.luna.storynote.ui.loadDesktopPinyinFontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ReaderLiteracyUxTest {
    private fun groupStrings(
        text: String,
        contextualPhrases: List<ClausePhraseSpan> = emptyList(),
        maxGroupClusters: Int = 4,
    ): List<String> {
        val clusters = RubyClusterer.annotateAndCluster(text)
        val grouped = groupClustersByWord(
            text = text,
            clusters = clusters,
            contextualPhrases = contextualPhrases,
            maxGroupClusters = maxGroupClusters,
        )
        return grouped.map { wg -> wg.joinToString("") { cl -> cl.cells.joinToString("") { it.charText } } }
    }

    @Test
    fun wordAwareGroupingKeepsCommonWordsAndTrailingPunctuationTogether() {
        val text = "小恐龙走出房间，走进大森林。"
        val groups = groupStrings(text)
        assertEquals(text, groups.joinToString(""))
        assertTrue("Expected 小恐龙 unsplit, got $groups", "小恐龙" in groups)
        assertTrue("Expected 走出 unsplit, got $groups", "走出" in groups)
        assertTrue("Expected 房间， attached together, got $groups", "房间，" in groups)
        assertTrue("Expected 走进 unsplit, got $groups", "走进" in groups)
        assertTrue("Expected 大森林。 attached together, got $groups", "大森林。" in groups)
    }

    @Test
    fun wordAwareGroupingHonorsContextualPhrasesAndIgnoresMalformedSpans() {
        val text = "小恐龙噗噗跳进了棉花糖池。"
        val phrases = listOf(
            ClausePhraseSpan(startOffset = 3, endOffset = 5, word = "噗噗"),
            ClausePhraseSpan(startOffset = 8, endOffset = 11, word = "棉花糖"),
            // Malformed spans that must be ignored safely
            ClausePhraseSpan(startOffset = -1, endOffset = 2, word = "坏"),
            ClausePhraseSpan(startOffset = 0, endOffset = 2, word = "不匹配"),
            ClausePhraseSpan(startOffset = 20, endOffset = 25, word = "越界"),
        )
        val groups = groupStrings(text, contextualPhrases = phrases)
        assertEquals(text, groups.joinToString(""))
        assertTrue("Expected contextual phrase 噗噗 intact, got $groups", "噗噗" in groups)
        assertTrue("Expected contextual phrase 棉花糖 intact, got $groups", "棉花糖" in groups)
    }

    @Test
    fun wordAwareGroupingKeepsOpeningAndClosingQuotesBoundToWord() {
        val text = "他说：“房间”在大森林里！"
        val groups = groupStrings(text)
        assertEquals(text, groups.joinToString(""))
        assertTrue("Expected quoted word “房间” intact, got $groups", "“房间”" in groups)
        assertTrue("Expected trailing punct bound to word, got $groups", groups.last().endsWith("！"))
    }

    @Test
    fun wordAwareGroupingFallsBackToSingleClustersForOverlyLongSpans() {
        val text = "超级无敌棉花糖火山喷发了。"
        val longPhrase = ClausePhraseSpan(startOffset = 0, endOffset = 7, word = "超级无敌棉花糖")
        val groups = groupStrings(text, contextualPhrases = listOf(longPhrase), maxGroupClusters = 4)
        assertEquals(text, groups.joinToString(""))
        assertTrue("Expected oversized span split into safe clusters, got $groups", groups.none { it == "超级无敌棉花糖" })
        assertTrue("Expected individual chars for oversized span, got $groups", groups.take(7) == listOf("超", "级", "无", "敌", "棉", "花", "糖"))
    }

    @Test
    fun bundledSchoolPinyinFontLoadsAndStaysLightweight() {
        val stream = javaClass.getResourceAsStream("/fonts/pinyin_school.ttf")
        assertNotNull("Expected /fonts/pinyin_school.ttf in desktop resources", stream)
        val bytes = stream!!.use { it.readBytes() }
        assertTrue("Expected font < 150KB, got ${bytes.size} bytes", bytes.size in 10_000..(150 * 1024))
        val fontFamily = loadDesktopPinyinFontFamily()
        assertNotEquals("Expected loaded TTF FontFamily rather than default SansSerif fallback", FontFamily.SansSerif, fontFamily)
    }

    @Test
    fun highlightSunHasClearVisualContrastOverBookPaper() {
        val delta = abs(BookPaper.red - HighlightSun.red) +
            abs(BookPaper.green - HighlightSun.green) +
            abs(BookPaper.blue - HighlightSun.blue)
        assertTrue("HighlightSun must be clearly distinguishable over BookPaper (delta=$delta)", delta >= 0.25f)
    }
}

package com.luna.storynote

import com.luna.storynote.literacy.EnglishWordDictionary
import com.luna.storynote.literacy.LiteracyEngine
import com.luna.storynote.literacy.PinyinAnnotator
import com.luna.storynote.literacy.StoryBookFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishLiteracyTest {

    @Test
    fun englishWordSegmentationHandlesWordsAndPossessives() {
        val sentence = "For my sister's daughter, everyone is welcome to the forest."
        val cells = PinyinAnnotator.annotateToCells(sentence)
        assertTrue("Expected sister's kept as one token, got ${cells.map { it.charText }}", cells.any { it.charText == "sister's" })

        val forestIdx = sentence.indexOf("forest")
        val forestSpan = LiteracyEngine.findWordAt(sentence, forestIdx + 2)
        assertNotNull(forestSpan)
        assertEquals("forest", forestSpan!!.word)
        assertTrue(forestSpan.isEnglish)

        val sisterIdx = sentence.indexOf("sister's")
        val sisterSpan = LiteracyEngine.findWordAt(sentence, sisterIdx + 1)
        assertNotNull(sisterSpan)
        assertEquals("sister's", sisterSpan!!.word)
    }

    @Test
    fun offlineDictionaryResolvesDirectInflectedAndSyllables() {
        val forest = EnglishWordDictionary.lookup("forest")
        assertNotNull(forest)
        assertTrue(forest!!.meaningZh.contains("森林"))
        assertEquals(listOf("for", "est"), forest.syllables)

        val came = EnglishWordDictionary.lookup("came")
        assertNotNull(came)
        assertEquals("come", came!!.lemma)
        assertTrue(came.meaningZh.contains("来"))

        val making = EnglishWordDictionary.lookup("making")
        assertNotNull(making)
        assertEquals("make", making!!.lemma)

        val sitting = EnglishWordDictionary.lookup("sitting")
        assertNotNull(sitting)
        assertEquals("sit", sitting!!.lemma)

        val sisters = EnglishWordDictionary.lookup("sister's")
        assertNotNull(sisters)
        assertEquals("sister", sisters!!.lemma)
        assertTrue(sisters.meaningZh.contains("姐姐") || sisters.meaningZh.contains("妹妹"))

        assertEquals(listOf("Sat", "ur", "day"), EnglishWordDictionary.splitSyllables("Saturday"))
        assertEquals(listOf("wel", "come"), EnglishWordDictionary.splitSyllables("welcome"))
    }

    @Test
    fun englishSentenceSplitsIntoNaturalClausesInsteadOfTinyTwoWordFragments() {
        val text = "This is the first day she came to the forest and everyone is welcome home."
        val clauses = StoryBookFormatter.splitIntoClauses(text)
        assertEquals("74-char natural English sentence should remain intact as 1 clause, got $clauses", listOf(text), clauses)

        val twoSentences = "Today is Saturday, and I am sitting in front of my computer. For my sister's daughter, I am making an audio book app."
        val multi = StoryBookFormatter.splitIntoClauses(twoSentences)
        assertEquals("Two natural English sentences should split cleanly into 2 clauses, got $multi", 2, multi.size)
        assertEquals(twoSentences, StoryBookFormatter.joinClausesReadable(multi))
    }
}

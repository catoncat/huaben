package com.luna.storynote

import com.luna.storynote.storage.ShowcaseBookSeeder
import com.luna.storynote.storage.StoryBookRepository
import com.luna.storynote.ui.buildWordExcerpt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ShelfAndWordBoxUxTest {
    @Test
    fun showcaseSeederSeedsOnceOnFirstLaunchAndNeverResurrectsAfterDeletion() {
        val tmp = createTempDirectory("showcase-seeder-").toFile()
        try {
            val storageRoot = File(tmp, "storage").apply { mkdirs() }
            val sentinelDir = File(tmp, "sentinel").apply { mkdirs() }

            val seeded = ShowcaseBookSeeder.seedIfFirstLaunch(storageRoot, sentinelDir)
            assertTrue("First launch on empty shelf should seed showcase book", seeded)
            assertTrue(
                "Sentinel file should be written after seeding",
                File(sentinelDir, ".showcase_seeded_v1").isFile,
            )

            val repo = StoryBookRepository(storageRoot)
            val books = repo.listBooks()
            assertEquals(1, books.size)
            val showcase = books.first()
            assertEquals("小恐龙来到了大森林里", showcase.title)
            assertTrue(showcase.clauses.any { it.text.contains("星星地图") })

            val cards = repo.listCollectedWords()
            assertEquals(2, cards.size)
            for (card in cards) {
                assertTrue(
                    "Collected card '${card.word}' clauseText '${card.clauseText}' must contain '${card.word}'",
                    card.clauseText.contains(card.word),
                )
            }

            assertTrue(repo.deleteBook(showcase.id))
            assertTrue(repo.listBooks().isEmpty())

            val reseeded = ShowcaseBookSeeder.seedIfFirstLaunch(storageRoot, sentinelDir)
            assertFalse("Deleting all books must not resurrect showcase book on restart", reseeded)
            assertTrue(repo.listBooks().isEmpty())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun showcaseSeederSkipsWhenUserAlreadyHasBooks() {
        val tmp = createTempDirectory("showcase-existing-").toFile()
        try {
            val storageRoot = File(tmp, "storage").apply { mkdirs() }
            val sentinelDir = File(tmp, "sentinel").apply { mkdirs() }
            val repo = StoryBookRepository(storageRoot)
            val userBook = repo.createBlankBook()
            repo.updateBookTitleAndCover(userBook.id, newTitle = "我的第一本书")

            val seeded = ShowcaseBookSeeder.seedIfFirstLaunch(storageRoot, sentinelDir)
            assertFalse(seeded)
            assertEquals(1, repo.listBooks().size)
            assertEquals("我的第一本书", repo.listBooks().first().title)
            assertTrue(File(sentinelDir, ".showcase_seeded_v1").isFile)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun buildWordExcerptPreservesTargetWordAcrossShortMiddleTailAndMissingCases() {
        val shortSentence = "小恐龙来到了大森林里。"
        assertEquals(shortSentence, buildWordExcerpt(shortSentence, "大森林", maxChars = 26))
        assertEquals("", buildWordExcerpt("   ", "小恐龙", maxChars = 26))

        val longSentence = "从前有一只蓝色的小恐龙，带着会发光的星星地图，穿过云朵去温暖的山洞找小狐狸玩耍。"

        // Middle word: centered window with both ellipses
        val mid = buildWordExcerpt(longSentence, "星星地图", maxChars = 20)
        assertTrue("Middle excerpt '$mid' must contain target word", mid.contains("星星地图"))
        assertTrue(mid.startsWith("…") && mid.endsWith("…"))
        assertTrue(mid.length <= 20)

        // Head word: no leading ellipsis
        val head = buildWordExcerpt(longSentence, "从前", maxChars = 20)
        assertTrue(head.contains("从前"))
        assertFalse(head.startsWith("…"))
        assertTrue(head.endsWith("…"))
        assertTrue(head.length <= 20)

        // Tail word: no trailing ellipsis, keeps target word at end
        val tail = buildWordExcerpt(longSentence, "玩耍", maxChars = 20)
        assertTrue("Tail excerpt '$tail' must contain target word", tail.contains("玩耍"))
        assertTrue(tail.startsWith("…"))
        assertFalse(tail.endsWith("…"))
        assertTrue(tail.length <= 20)

        // Missing word: falls back cleanly with trailing ellipsis
        val missing = buildWordExcerpt(longSentence, "宇宙飞船", maxChars = 20)
        assertTrue(missing.endsWith("…"))
        assertEquals(20, missing.length)
    }
}

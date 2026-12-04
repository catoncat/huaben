package com.luna.storynote.e2e

import com.luna.storynote.BookStudioController
import com.luna.storynote.e2e.fixtures.FakePlatformEnvironment
import com.luna.storynote.e2e.fixtures.HeadlessUiHarness
import com.luna.storynote.storage.StoryBookRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 排版探针：验证平板横屏（853×533dp @3x）下默认打开故事书进入全屏沉浸纵向滚动阅读：
 * 1) 顶部工具栏与悬浮麦克风默认隐藏（不占顶部空间、不遮挡正文）；
 * 2) 正文填满宽屏且无 3 行断页问题；
 * 3) 点击边缘热区可正常呼出工具栏。
 */
class ReaderLayoutProbeTest {
    @Rule @JvmField val tmp = TemporaryFolder()

    private val story = (1..12).joinToString("") { idx ->
        val sents = listOf(
            "小恐龙慢慢的走出了房间，",
            "他往前走啊走，走啊走，终于来到了大森林。",
            "森林里静悄悄的，一只小伙伴都没有。",
            "他喊了一声，回声传了好远。",
            "忽然树后面跳出来一只小松鼠，",
            "手里还抱着一颗大松果。",
        )
        sents[idx % sents.size]
    }

    @Test
    fun renderTabletLandscapeReader() {
        val env = FakePlatformEnvironment(tmp.newFolder("env"))
        val repo = StoryBookRepository(env.storageRoot)
        val bookId = repo.createBlankBook().id
        val takeId = "take_probe"
        val takeWav = env.writeDeterministicWav(File(env.storageRoot, "staging/$takeId.wav"), 4000)
        repo.insertUtteranceWithClauses(bookId, null, story, takeId, takeWav, 0L, 4000L, 4000L, false)
        repo.updateBookTitleAndCover(bookId, "小恐龙来到了大森林里", null, 0, 0)

        val controller = BookStudioController(env)
        try {
            val deadline = System.currentTimeMillis() + 3000L
            while (controller.uiState.value.books.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L)
            }
            controller.openBook(bookId)

            HeadlessUiHarness.openSession(
                controller = controller,
                widthDp = 853,
                heightDp = 533,
                density = 3f,
            ).use { session ->
                val initial = session.renderFrames(16)
                assertFalse("Default book open must hide top-right action pill", initial.hasTag("read_along_button"))
                assertFalse("Default book open must hide back button", initial.hasTag("back_button"))
                assertFalse("Default book open must hide mic FAB", initial.hasTag("mic_button"))
                assertTrue("Reader chrome toggle must remain reachable", initial.hasTag("reader_chrome_toggle"))

                val visibleClauses = initial.testTags.count { it.startsWith("clause_row_") }
                assertTrue("Full-screen tablet scroll should display >= 6 clauses on first screen, got $visibleClauses", visibleClauses >= 6)

                val revealed = session.tapTag("reader_chrome_toggle")
                assertTrue("Tapping toggle reveals read-along button", revealed.hasTag("read_along_button"))
                assertTrue("Tapping toggle reveals back button", revealed.hasTag("back_button"))
                assertTrue("Tapping toggle reveals mic FAB", revealed.hasTag("mic_button"))
                assertTrue("Book title should sit cleanly below top toolbar", revealed.hasTag("book_title_block"))
                assertFalse("No extra rename-title pill clutter below title", revealed.hasTag("title_mic_button"))
                assertFalse("No persistent mid-book cursor banner clutter", revealed.hasTag("mid_story_cursor_banner"))

                val titleBox = revealed.boundsForTag("book_title_block")!!
                val readAlong = revealed.boundsForTag("read_along_button")!!
                assertTrue(
                    "Book title (top=${titleBox.topDp}) must sit cleanly below top toolbar (bottom=${readAlong.bottomDp})",
                    titleBox.topDp >= readAlong.bottomDp - 1f,
                )
            }
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun englishWordTapOpensEnglishDictionaryCard() {
        val env = FakePlatformEnvironment(tmp.newFolder("env-en"))
        val repo = StoryBookRepository(env.storageRoot)
        val bookId = repo.createBlankBook().id
        val takeWav = env.writeDeterministicWav(File(env.storageRoot, "staging/take_en.wav"), 2400)
        repo.insertUtteranceWithClauses(bookId, null, "Everyone is welcome to the forest.", "take_en", takeWav, 0L, 2400L, 2400L, false)
        repo.updateBookTitleAndCover(bookId, "Forest Day", null, 0, 0)

        val controller = BookStudioController(env)
        try {
            val deadline = System.currentTimeMillis() + 3000L
            while (controller.uiState.value.books.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L)
            }
            controller.openBook(bookId)
            val clause = controller.uiState.value.activeBook!!.clauses.first()
            controller.onCharacterTapped(clause, clause.text.indexOf("forest") + 1)

            HeadlessUiHarness.openSession(controller, 853, 533, density = 3f).use { session ->
                val frame = session.renderFrames(12)
                assertTrue("Expected English word sheet open", frame.hasTag("english_word_sheet"))
                assertTrue("Expected Chinese meaning for forest", frame.hasText("森林"))
                assertTrue("Expected IPA phonetic for forest", frame.hasText("/ˈfɒrɪst/"))
                assertTrue("Expected collect button on English card", frame.hasTag("word_sheet_collect"))
            }
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun longPressSentenceOpensMinimalFourActionCapsuleWithoutClauseDots() {
        val env = FakePlatformEnvironment(tmp.newFolder("clean_reader_e2e_root"))
        val repo = StoryBookRepository(env.storageRoot)
        val bookId = repo.createBlankBook().id
        val takeWav = env.writeDeterministicWav(File(env.storageRoot, "staging/take_clean.wav"), 3200)
        repo.insertUtteranceWithClauses(bookId, null, "从前有一只小兔子。他住在彩虹森林里。", "take_clean", takeWav, 0L, 3200L, 3200L, false)
        repo.updateBookTitleAndCover(bookId, "小兔子森林", null, 0, 0)

        val controller = BookStudioController(env)
        try {
            val deadline = System.currentTimeMillis() + 3000L
            while (controller.uiState.value.books.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L)
            }
            controller.openBook(bookId)
            val clauses = controller.uiState.value.activeBook!!.clauses
            assertTrue("Expected at least 2 clauses", clauses.size >= 2)
            val firstClauseId = clauses.first().id

            HeadlessUiHarness.openSession(controller, 533, 853, density = 3f).use { session ->
                val initial = session.renderFrames(10)
                assertFalse("Clause dots should be removed for pure storybook reading", initial.hasTag("clause_dot_$firstClauseId"))
                assertFalse("No mid-story cursor banner clutter", initial.hasTag("mid_story_cursor_banner"))
                assertTrue("Clause row tag must exist for long-press", initial.hasTag("clause_row_$firstClauseId"))

                val selected = session.longPressTag("clause_row_$firstClauseId")
                assertEquals(firstClauseId, controller.uiState.value.selectedClauseId)
                assertTrue(selected.hasTag("edit_play_button"))
                assertTrue(selected.hasTag("edit_rerecord_button"))
                assertTrue(selected.hasTag("edit_insert_after_button"))
                assertTrue(selected.hasTag("edit_erase_button"))
                assertFalse("Duplicate per-clause AI revise removed", selected.hasTag("edit_voice_revise_button"))
                assertFalse("Duplicate per-clause history removed", selected.hasTag("edit_time_machine_button"))
            }
        } finally {
            controller.dispose()
        }
    }
}

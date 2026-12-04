package com.luna.storynote

import com.luna.storynote.model.BookPageLayout
import com.luna.storynote.model.Clause
import com.luna.storynote.model.StoryBook
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.io.path.createTempDirectory

/** 分页不能丢句：所有 clause 必须按顺序出现在页面里。 */
class PaginationIntegrityTest {

    private fun book(clauses: List<Clause>): StoryBook = StoryBook(
        id = "b1", bookNumber = 1, title = "测试", titleAudioFileName = "",
        coverColorIndex = 0, emblemIndex = 0, clauses = clauses, takes = emptyList(),
        createdAtMs = 1L, updatedAtMs = 1L,
        bookDir = createTempDirectory("pag").toFile(),
    )

    @Test
    fun everyClauseAppearsOnceInOrder() {
        val sents = listOf(
            "小恐龙慢慢的走出了房间，",
            "他往前走啊走，走啊走，终于来到了大森林。",
            "森林里静悄悄的，一只小伙伴都没有。",
            "他喊了一声，回声传了好远。",
            "忽然树后面跳出来一只小松鼠，",
            "手里还抱着一颗大松果。",
        )
        val clauses = (1..20).map { idx -> Clause("c$idx", sents[(idx - 1) % sents.size]) }
        BookPageLayout.charsPerLine = 15
        BookPageLayout.linesPerPage = 7
        BookPageLayout.firstPageLinePenalty = 2
        val pages = book(clauses).paginate()
        pages.forEach { p ->
            println("PAGE ${p.pageIndex}: " + p.paragraphs.joinToString(" | ") { g -> g.clauses.joinToString("") { it.text } })
        }
        val paged = pages.flatMap { it.paragraphs.flatMap { g -> g.clauses.map { c -> c.id } } }
        assertEquals("clauses must be preserved in order", clauses.map { it.id }, paged)
    }
}

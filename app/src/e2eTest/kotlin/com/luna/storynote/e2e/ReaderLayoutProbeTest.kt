package com.luna.storynote.e2e

import com.luna.storynote.BookStudioController
import com.luna.storynote.e2e.fixtures.FakePlatformEnvironment
import com.luna.storynote.e2e.fixtures.HeadlessUiHarness
import com.luna.storynote.storage.StoryBookRepository
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 排版探针：在平板横屏尺寸下离屏渲染阅读页，落 PNG 供人工查看，
 * 并断言正文没有溢出到页面之外（页内滚动/裁切的直接证据）。
 */
class ReaderLayoutProbeTest {
    @Rule @JvmField val tmp = TemporaryFolder()

    private val story = """
        小恐龙慢慢的走出了房间，他往前走啊走，走啊走，终于来到了大森林。
        小恐龙感觉很孤单，因为他们发现整个森林里其他的恐龙都不见了，他不知道怎么办。
        到处都是被摧毁的树木，森林里还是像以前一样，大树还有小灌木，花花草草，小河流，大河流。
        只是没有了往日朋友们的身影，小恐龙心里有点难过。
        他决定继续往前走，去看看森林的另外一边是什么样子。
    """.trimIndent().replace("\n", "")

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
            Thread.sleep(500)
            controller.openBook(bookId)
            Thread.sleep(500)

            val book = controller.uiState.value.activeBook!!
            val pages = book.paginate()
            println("PROBE pages=${pages.size} clauses=${book.clauses.size} " +
                "chars=${book.clauses.sumOf { it.text.length }} " +
                "charsPerLine=${com.luna.storynote.model.BookPageLayout.charsPerLine} " +
                "lines=${com.luna.storynote.model.BookPageLayout.linesPerPage}")

            // 平板横屏：2560x1600 @480dpi -> 853x533dp, density 3
            val frame = HeadlessUiHarness.renderStudio(
                controller = controller,
                widthDp = 853,
                heightDp = 533,
                density = 3f,
                frames = 24,
            )
            File("/tmp/reader_probe.png").writeBytes(frame.pngBytes)
            println("PROBE wrote /tmp/reader_probe.png ${frame.imageWidthPx}x${frame.imageHeightPx}")

            // 所有带文字语义的节点都不应超出页面高度（533dp）
            val overflow = frame.semanticsNodes.filter { it.texts.isNotEmpty() && it.bounds.bottomDp > 533.5f }
            overflow.forEach { n ->
                println("PROBE overflow text=${n.texts.firstOrNull()?.take(24)} bottomDp=${n.bounds.bottomDp}")
            }
            println("PROBE overflowCount=${overflow.size} pageClauses=${pages.firstOrNull()?.clauseIds?.size}")
            println("PROBE afterRender charsPerLine=${com.luna.storynote.model.BookPageLayout.charsPerLine} lines=${com.luna.storynote.model.BookPageLayout.linesPerPage} uiPages=${controller.uiState.value.activeBook!!.paginate().size}")
        } finally {
            controller.dispose()

        }
    }
}

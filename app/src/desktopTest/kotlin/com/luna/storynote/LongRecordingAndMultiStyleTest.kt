package com.luna.storynote

import com.luna.storynote.ai.AiGatewayClient
import com.luna.storynote.ai.FullBookAiEditorAgent
import com.luna.storynote.ai.IllustrationAgent
import com.luna.storynote.agent.ToolBus
import com.luna.storynote.audio.TranscriptUtils
import com.luna.storynote.literacy.FullTextAudioAligner
import com.luna.storynote.literacy.StoryBookFormatter
import com.luna.storynote.model.AiGatewayConfig
import com.luna.storynote.model.AudioSpan
import com.luna.storynote.model.BookBible
import com.luna.storynote.model.Clause
import com.luna.storynote.model.IllustrationStyle
import com.luna.storynote.storage.StoryBookRepository
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files

class LongRecordingAndMultiStyleTest {

    @Test
    fun detectsDoubao42SecondRollingWindowResetWithoutFalsePositives() {
        val longPrev = "有一个小男孩，他很调皮，经常捣蛋，然后他喜欢恶作剧，然后这一天他来到了山上那个呃玩，然后他看到有很多那个人在放那个羊，然后他就往羊群那边喊，说狼来了，狼来了，然后那些人就呃，听到他的呼喊就呃，赶忙把羊全部都赶回去了，羊圈花了很。"
        assertTrue(
            "Must detect silent server reset from 114 chars down to '大的'",
            TranscriptUtils.isLikelyServerWindowReset(longPrev, "大的"),
        )
        assertFalse(
            "Normal streaming growth must not trigger reset",
            TranscriptUtils.isLikelyServerWindowReset("有一个小男孩，他很调皮", "有一个小男孩，他很调皮，经常捣蛋"),
        )
        assertFalse(
            "Minor ASR wording refinement sharing prefix must not trigger reset",
            TranscriptUtils.isLikelyServerWindowReset("有一个小男孩，他很调皮捣蛋", "有一个小男孩他调皮"),
        )
        assertFalse(
            "Short utterances under 6 units must not trigger false reset",
            TranscriptUtils.isLikelyServerWindowReset("有一个小", "大象"),
        )
    }

    @Test
    fun englishAutoTitleAndFullTextReconcileHealLegacyFragments() {
        val title = StoryBookFormatter.deriveStoryTitle(
            listOf("Today is Saturday, and I am sitting in front of my computer."),
            storyNumber = 2,
        )
        assertEquals("Today is Saturday", title)

        val root = Files.createTempDirectory("storynote_en_heal").toFile()
        val repo = StoryBookRepository(root)
        val blank = repo.createBlankBook()
        val legacyBook = blank.copy(
            title = "Today is Sat",
            clauses = listOf(
                Clause("c1", "Today is", AudioSpan("t1", 0, 1000)),
                Clause("c2", "Saturday,", AudioSpan("t1", 1000, 2000)),
                Clause("c3", "and I am", AudioSpan("t1", 2000, 3000)),
                Clause("c4", "sitting in front of", AudioSpan("t1", 3000, 4500)),
                Clause("c5", "my computer.", AudioSpan("t1", 4500, 6000)),
                Clause("c6", "For my sister", AudioSpan("t1", 6000, 7500)),
                Clause("c7", "'s daughter.", AudioSpan("t1", 7500, 8800)),
            ),
        )

        val rendered = FullTextAudioAligner.renderEditableFullText(legacyBook)
        assertTrue("Spaces should be restored between English clauses: $rendered", rendered.contains("Today is Saturday, and I am"))
        assertTrue("Contraction/possessive should stay glued without stray space: $rendered", rendered.contains("sister's daughter."))

        val reconciled = FullTextAudioAligner.reconcileBook(legacyBook, "Today is Saturday", rendered)
        assertTrue(reconciled.hasMeaningfulChange)
        assertEquals("Today is Saturday", reconciled.title)
        assertEquals("7 fragmented English clauses should merge into 2 natural sentences, got ${reconciled.clauses.map { it.text }}", 2, reconciled.clauses.size)
        assertEquals(0L, reconciled.clauses[0].audioSpan?.startMs)
        assertEquals(6000L, reconciled.clauses[0].audioSpan?.endMs)
        root.deleteRecursively()
    }

    @Test
    fun eightIllustrationStylesPersistPerBookAndCompileDistinctPrompts() {
        assertEquals(8, IllustrationStyle.entries.size)
        assertEquals(8, IllustrationStyle.entries.map { it.id }.distinct().size)
        for (style in IllustrationStyle.entries) {
            val bytes = IllustrationStyle::class.java.getResourceAsStream("/style_previews/${style.id}.jpg")?.use { it.readBytes() }
            assertTrue("Missing bundled preview image for ${style.id}", bytes != null && bytes.size > 5_000)
            val bmp = decodeBytesToImageBitmap(bytes!!)
            assertTrue("Preview image failed to decode for ${style.id}", bmp != null && bmp.width >= 300 && bmp.height >= 200)
        }

        val root = Files.createTempDirectory("storynote_art_styles").toFile()
        val repo = StoryBookRepository(root)
        val book = repo.createBlankBook()
        assertEquals(IllustrationStyle.WATERCOLOR, book.artStyle)

        repo.updateBookTitleAndCover(book.id, artStyleId = IllustrationStyle.CHINESE_INK.id)
        val reloaded = repo.getBook(book.id)!!
        assertEquals(IllustrationStyle.CHINESE_INK, reloaded.artStyle)

        val agent = IllustrationAgent(AiGatewayClient(), ToolBus(repo))
        val bible = BookBible(bookId = book.id, protagonistTraits = listOf("小青蛙"))
        val watercolorPrompt = agent.compilePrompt("雨后森林", "小青蛙跳进池塘。", bible, IllustrationStyle.WATERCOLOR)
        val clayPrompt = agent.compilePrompt("雨后森林", "小青蛙跳进池塘。", bible, IllustrationStyle.CLAY_FELT)
        val inkPrompt = agent.compilePrompt("雨后森林", "小青蛙跳进池塘。", bible, IllustrationStyle.CHINESE_INK)

        assertTrue(watercolorPrompt.contains("watercolor"))
        assertTrue(clayPrompt.contains("wool felt") && clayPrompt.contains("clay"))
        assertTrue(inkPrompt.contains("Chinese ink") || inkPrompt.contains("水墨"))
        listOf(watercolorPrompt, clayPrompt, inkPrompt).forEach { p ->
            assertTrue("Every art style must preserve strict no-text guardrail: $p", p.contains("no text"))
        }
        root.deleteRecursively()
    }

    @Test
    fun fullBookAiEditorAgentPolishesAndAppliesCustomInstructions() {
        val aiJson = JSONObject()
            .put("title", "Today is Saturday")
            .put("body", "Today is Saturday, and I am sitting in front of my computer.\n\nI am making an audiobook app for my sister's daughter.")
            .put("summary", "已合并英文碎句并整理为两段")
        val chatPayload = JSONObject().put(
            "choices",
            listOf(
                mapOf(
                    "finish_reason" to "stop",
                    "message" to mapOf("role" to "assistant", "content" to "```json\n$aiJson\n```"),
                ),
            ),
        ).toString().toByteArray(Charsets.UTF_8)

        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/v1/chat/completions") { ex ->
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, chatPayload.size.toLong())
            ex.responseBody.use { it.write(chatPayload) }
        }
        srv.start()
        try {
            val agent = FullBookAiEditorAgent(AiGatewayClient(OkHttpClient()))
            val cfg = AiGatewayConfig(
                baseUrl = "http://127.0.0.1:${srv.address.port}",
                apiKey = "sk-test-fullbook",
                textModel = "gpt-test",
            )
            val res = agent.autoPolish(cfg, "Today is Sat", "Today is Saturday, and I am sitting.")
            assertTrue("Expected AI polish success: ${res.errorMessage}", res.applied)
            assertEquals("Today is Saturday", res.title)
            assertTrue(res.body!!.contains("sister's daughter."))
            assertEquals("已合并英文碎句并整理为两段", res.summary)
        } finally {
            srv.stop(0)
        }
    }
}

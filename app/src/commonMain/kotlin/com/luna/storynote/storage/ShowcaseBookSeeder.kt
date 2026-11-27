package com.luna.storynote.storage

import java.io.File

/**
 * Seeds the starter showcase picture book once on true first launch so new users
 * immediately have a warm illustrated-ready sample story and two Word Box cards,
 * while respecting subsequent deletions (never resurrecting after the user clears their shelf).
 */
object ShowcaseBookSeeder {
    private const val SENTINEL_FILE_NAME = ".showcase_seeded_v1"

    fun seedIfFirstLaunch(storageRoot: File, sentinelDir: File): Boolean {
        val sentinel = File(sentinelDir, SENTINEL_FILE_NAME)
        if (sentinel.isFile) return false

        val repo = StoryBookRepository(storageRoot)
        if (repo.listBooks().isNotEmpty()) {
            writeSentinel(sentinelDir, sentinel)
            return false
        }

        val book = repo.createBlankBook()
        val demoSentences = listOf(
            "小恐龙慢慢的走出了房间，他往前走啊走，走啊走，终于来到了大森林里。",
            "大森林里的树木绿油油的，阳光穿过树叶洒在软软的草地上。",
            "突然，一只聪明的小狐狸拿着星星地图跳了出来，邀请小恐龙一起去河边探险。",
            "他们开心地分享着棉花糖和冰淇淋，玩累了才回到温暖的山洞里睡觉。",
        )
        var afterId: String? = null
        for (sentence in demoSentences) {
            val (_, clip) = repo.insertSentenceClip(book.id, afterId, sentence, tempWavFile = null, durationSec = 0.0)
            afterId = clip.id
        }
        repo.updateBookTitleAndCover(
            bookId = book.id,
            newTitle = "小恐龙来到了大森林里",
            coverColorIndex = 0,
            emblemIndex = 1,
        )
        val fullBook = repo.getBook(book.id) ?: return false
        fullBook.clauses.firstOrNull { it.text.contains("小恐龙") }?.let { dinoClause ->
            repo.addWordBoxCard("小恐龙", listOf("xiǎo", "kǒng", "lóng"), fullBook, dinoClause)
        }
        fullBook.clauses.firstOrNull { it.text.contains("大森林") }?.let { forestClause ->
            repo.addWordBoxCard("大森林", listOf("dà", "sēn", "lín"), fullBook, forestClause)
        }
        writeSentinel(sentinelDir, sentinel)
        return true
    }

    private fun writeSentinel(sentinelDir: File, sentinel: File) {
        runCatching {
            sentinelDir.mkdirs()
            sentinel.writeText("v1\n", Charsets.UTF_8)
        }
    }
}

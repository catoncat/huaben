package com.luna.storynote.literacy

import java.util.concurrent.ConcurrentHashMap

data class EnglishDictEntry(
    val word: String,
    val ipa: String,
    val syllables: List<String>,
    val meaningZh: String,
    val lemma: String? = null,
) {
    val compactGloss: String
        get() = listOfNotNull(
            ipa.takeIf { it.isNotBlank() },
            meaningZh.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
}

/**
 * Offline Grade-1 to Grade-6 children's storybook English-Chinese dictionary with
 * morphological lemmatization (plurals, past tense, -ing, comparatives, possessives)
 * and rule-based phonics syllable splitting, plus an in-memory cache for live AI lookups.
 */
object EnglishWordDictionary {
    private val onlineCache = ConcurrentHashMap<String, EnglishDictEntry>()

    fun isEnglishWord(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        var hasAsciiLetter = false
        for (ch in t) {
            if (StoryBookFormatter.isCjk(ch)) return false
            if ((ch in 'a'..'z') || (ch in 'A'..'Z')) hasAsciiLetter = true
        }
        return hasAsciiLetter
    }

    fun cacheOnlineEntry(word: String, entry: EnglishDictEntry) {
        val key = normalizeKey(word)
        if (key.isNotEmpty()) {
            onlineCache[key] = entry
        }
    }

    fun lookup(rawWord: String): EnglishDictEntry? {
        val clean = rawWord.trim().trim('\'', '"', '.', ',', '!', '?', ';', ':')
        val key = normalizeKey(clean)
        if (key.isEmpty()) return null

        onlineCache[key]?.let { return it.copy(word = clean) }
        EnglishLexiconData.DIRECT_ENTRIES[key]?.let { (ipa, zh) ->
            return EnglishDictEntry(
                word = clean,
                ipa = ipa,
                syllables = splitSyllables(clean),
                meaningZh = zh,
            )
        }

        if (key.endsWith("'s") && key.length > 2) {
            val base = key.dropLast(2)
            lookupBase(clean, base, "名词所有格")?.let { return it }
        }

        IRREGULAR_LEMMAS[key]?.let { base ->
            lookupBase(clean, base)?.let { return it }
        }

        for (base in generateStemCandidates(key)) {
            lookupBase(clean, base)?.let { return it }
        }

        return null
    }

    private fun lookupBase(surfaceWord: String, baseKey: String, notePrefix: String? = null): EnglishDictEntry? {
        val direct = EnglishLexiconData.DIRECT_ENTRIES[baseKey]
            ?: onlineCache[baseKey]?.let { it.ipa to it.meaningZh }
            ?: return null
        val meaning = if (notePrefix != null) "${direct.second}（$notePrefix）" else direct.second
        return EnglishDictEntry(
            word = surfaceWord,
            ipa = direct.first,
            syllables = splitSyllables(surfaceWord),
            meaningZh = meaning,
            lemma = baseKey,
        )
    }

    private fun generateStemCandidates(key: String): List<String> {
        val out = LinkedHashSet<String>()
        if (key.endsWith("ies") && key.length > 4) out.add(key.dropLast(3) + "y")
        if (key.endsWith("ves") && key.length > 4) {
            out.add(key.dropLast(3) + "f")
            out.add(key.dropLast(3) + "fe")
        }
        if (key.endsWith("es") && key.length > 3) out.add(key.dropLast(2))
        if (key.endsWith("s") && !key.endsWith("ss") && key.length > 2) out.add(key.dropLast(1))
        if (key.endsWith("ied") && key.length > 4) out.add(key.dropLast(3) + "y")
        if (key.endsWith("ed") && key.length > 3) {
            val stem = key.dropLast(2)
            out.add(stem)
            out.add(stem + "e")
            if (stem.length >= 2 && stem.last() == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
        }
        if (key.endsWith("ing") && key.length > 4) {
            val stem = key.dropLast(3)
            out.add(stem)
            out.add(stem + "e")
            if (stem.length >= 2 && stem.last() == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
        }
        if (key.endsWith("ier") && key.length > 4) out.add(key.dropLast(3) + "y")
        if (key.endsWith("iest") && key.length > 5) out.add(key.dropLast(4) + "y")
        if (key.endsWith("er") && key.length > 3) {
            out.add(key.dropLast(2))
            out.add(key.dropLast(1))
        }
        if (key.endsWith("est") && key.length > 4) {
            out.add(key.dropLast(3))
            out.add(key.dropLast(2))
        }
        if (key.endsWith("ly") && key.length > 4) {
            out.add(key.dropLast(2))
            if (key.endsWith("ily")) out.add(key.dropLast(3) + "y")
        }
        return out.toList()
    }

    /**
     * Child-friendly rule-based English phonics syllable splitter (e.g. `forest` -> `["for", "est"]`,
     * `Saturday` -> `["Sat", "ur", "day"]`, `computer` -> `["com", "pu", "ter"]`).
     */
    fun splitSyllables(rawWord: String): List<String> {
        val word = rawWord.trim()
        if (word.length <= 3) return listOf(word)
        val lower = word.lowercase()
        EXPLICIT_SYLLABLES[lower]?.let { parts ->
            return restoreCase(word, parts)
        }

        val vowels = setOf('a', 'e', 'i', 'o', 'u', 'y')
        val nuclei = mutableListOf<IntRange>()
        var i = 0
        while (i < lower.length) {
            if (lower[i] in vowels) {
                val start = i
                while (i < lower.length && lower[i] in vowels) i++
                nuclei.add(start until i)
            } else {
                i++
            }
        }
        if (nuclei.size > 1) {
            val last = nuclei.last()
            val isTrailingSilentE = last.first == lower.lastIndex &&
                lower[last.first] == 'e' &&
                !(lower.length >= 3 && lower[lower.lastIndex - 1] == 'l' && lower[lower.lastIndex - 2] !in vowels)
            if (isTrailingSilentE) {
                nuclei.removeAt(nuclei.lastIndex)
            }
        }
        if (nuclei.size <= 1) return listOf(word)

        val cuts = mutableListOf(0)
        for (nIdx in 0 until nuclei.lastIndex) {
            val prevEnd = nuclei[nIdx].last + 1
            val nextStart = nuclei[nIdx + 1].first
            val gap = nextStart - prevEnd
            val cut = when {
                gap <= 0 -> nextStart
                gap == 1 -> prevEnd
                gap == 2 -> {
                    val pair = lower.substring(prevEnd, nextStart)
                    if (pair in INSEPARABLE_ONSETS) prevEnd else prevEnd + 1
                }
                else -> {
                    val tail2 = lower.substring(nextStart - 2, nextStart)
                    if (tail2 in INSEPARABLE_ONSETS) nextStart - 2 else prevEnd + 1
                }
            }
            if (cut > cuts.last() && cut < word.length) {
                cuts.add(cut)
            }
        }
        cuts.add(word.length)
        return (0 until cuts.lastIndex).map { idx -> word.substring(cuts[idx], cuts[idx + 1]) }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(word) }
    }

    private fun restoreCase(original: String, lowerParts: List<String>): List<String> {
        if (lowerParts.sumOf { it.length } != original.length) return lowerParts
        val out = ArrayList<String>(lowerParts.size)
        var pos = 0
        for (p in lowerParts) {
            out.add(original.substring(pos, pos + p.length))
            pos += p.length
        }
        return out
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace('\u2019', '\'')

    private val INSEPARABLE_ONSETS = setOf(
        "bl", "br", "ch", "cl", "cr", "dr", "fl", "fr", "gh", "gl", "gr",
        "ph", "pl", "pr", "sc", "sh", "sk", "sl", "sm", "sn", "sp", "st", "sw", "th", "tr", "tw", "wh", "wr",
    )

    private val EXPLICIT_SYLLABLES = mapOf(
        "saturday" to listOf("sat", "ur", "day"), "sunday" to listOf("sun", "day"),
        "monday" to listOf("mon", "day"), "tuesday" to listOf("tues", "day"),
        "wednesday" to listOf("wednes", "day"), "thursday" to listOf("thurs", "day"),
        "friday" to listOf("fri", "day"), "today" to listOf("to", "day"),
        "tomorrow" to listOf("to", "mor", "row"), "yesterday" to listOf("yes", "ter", "day"),
        "everyone" to listOf("ev", "ery", "one"), "everybody" to listOf("ev", "ery", "bod", "y"),
        "everything" to listOf("ev", "ery", "thing"), "welcome" to listOf("wel", "come"),
        "forest" to listOf("for", "est"), "computer" to listOf("com", "pu", "ter"),
        "programming" to listOf("pro", "gram", "ming"), "daughter" to listOf("daugh", "ter"),
        "sister" to listOf("sis", "ter"), "audio" to listOf("au", "di", "o"),
        "dinosaur" to listOf("di", "no", "saur"), "beautiful" to listOf("beau", "ti", "ful"),
        "butterfly" to listOf("but", "ter", "fly"), "elephant" to listOf("el", "e", "phant"),
        "rainbow" to listOf("rain", "bow"), "sunshine" to listOf("sun", "shine"),
        "animal" to listOf("an", "i", "mal"), "family" to listOf("fam", "i", "ly"),
        "morning" to listOf("morn", "ing"), "evening" to listOf("eve", "ning"),
        "sitting" to listOf("sit", "ting"), "making" to listOf("mak", "ing"),
        "little" to listOf("lit", "tle"), "rabbit" to listOf("rab", "bit"),
        "squirrel" to listOf("squir", "rel"), "hedgehog" to listOf("hedge", "hog"),
        "mushroom" to listOf("mush", "room"), "cabbage" to listOf("cab", "bage"),
        "adventure" to listOf("ad", "ven", "ture"), "spaceship" to listOf("space", "ship"),
        "story" to listOf("sto", "ry"),
    )

    private val IRREGULAR_LEMMAS = mapOf(
        "am" to "be", "is" to "be", "are" to "be", "was" to "be", "were" to "be", "been" to "be",
        "has" to "have", "had" to "have", "does" to "do", "did" to "do", "done" to "do",
        "went" to "go", "gone" to "go", "came" to "come", "saw" to "see", "seen" to "see",
        "ate" to "eat", "eaten" to "eat", "drank" to "drink", "drunk" to "drink",
        "made" to "make", "said" to "say", "told" to "tell", "took" to "take", "taken" to "take",
        "gave" to "give", "given" to "give", "got" to "get", "gotten" to "get",
        "found" to "find", "ran" to "run", "flew" to "fly", "flown" to "fly",
        "slept" to "sleep", "wrote" to "write", "written" to "write", "spoke" to "speak", "spoken" to "speak",
        "sat" to "sit", "stood" to "stand", "felt" to "feel", "kept" to "keep", "left" to "leave",
        "met" to "meet", "put" to "put", "heard" to "hear", "held" to "hold", "brought" to "bring",
        "bought" to "buy", "caught" to "catch", "taught" to "teach", "thought" to "think",
        "knew" to "know", "known" to "know", "grew" to "grow", "grown" to "grow",
        "sang" to "sing", "sung" to "sing", "swam" to "swim", "swum" to "swim",
        "fell" to "fall", "fallen" to "fall", "broke" to "break", "broken" to "break",
        "children" to "child", "men" to "man", "women" to "woman", "mice" to "mouse",
        "feet" to "foot", "teeth" to "tooth", "geese" to "goose", "leaves" to "leaf",
        "better" to "good", "best" to "good", "worse" to "bad", "worst" to "bad",
        "more" to "many", "most" to "many", "don't" to "do", "doesn't" to "do",
        "didn't" to "do", "can't" to "can", "won't" to "will", "it's" to "it",
        "i'm" to "i", "you're" to "you", "we're" to "we", "they're" to "they",
        "he's" to "he", "she's" to "she", "that's" to "that", "there's" to "there",
    )
}

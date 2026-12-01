package com.kingzcheung.xime.data

import android.content.Context
import com.kingzcheung.xime.clipboard.AndroidPinyinInitials
import com.kingzcheung.xime.clipboard.ClipboardLiveQuery
import com.kingzcheung.xime.clipboard.ClipboardSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Emoji search: what the search field matches, read the same way as clipboard search
 * ([ClipboardLiveQuery]). Chinese words come from the 雾凇 emoji table already in the package
 * (开心 → 😄 😊); each word also keeps its pinyin initials, so a composition being typed finds it
 * by its keys ("kx", on the 9-key keypad "59"). English words are the Unicode names of the emoji
 * (smile, cat, heart). Only emoji the panel itself can draw are returned, in panel order.
 */
internal class EmojiSearchIndex(
    entries: List<Entry>,
    panelOrder: List<String>,
    private val initialOf: (Char) -> Char?,
) {
    /** One search word and the emoji it finds. [initials] is empty for English names. */
    data class Entry(val word: String, val initials: String, val emojis: List<String>)

    private val entries = entries.toList()
    private val position: Map<String, Int> = HashMap<String, Int>().apply {
        panelOrder.forEachIndexed { index, emoji -> putIfAbsent(emoji, index) }
    }

    val size get() = entries.size

    /**
     * [candidate] is the first candidate of the composition (开心 while kai'xin is typed): its emoji
     * come first, then everything its pinyin initials match, as clipboard search matches them.
     */
    fun search(query: ClipboardLiveQuery, candidate: String? = null, limit: Int = RESULT_LIMIT): List<String> {
        if (query.isBlank) return emptyList()
        val best = HashMap<String, Int>()
        fun hit(entry: Entry, rank: Int) {
            for (emoji in entry.emojis) {
                val old = best[emoji]
                if (old == null || rank < old) best[emoji] = rank
            }
        }
        if (query.composing.isBlank()) {
            // Like clipboard search without a composition: the text itself, or pinyin initials.
            val text = query.text.trim().lowercase()
            val letters = text.all { it in 'a'..'z' || it in '0'..'9' }
            for (entry in entries) {
                val rank = wordRank(entry.word, text)
                    ?: if (letters && entry.initials.isNotEmpty()) initialsRank(entry.initials, text) else null
                if (rank != null) hit(entry, rank)
            }
        } else {
            // A composition being typed: the committed text and the composition as pinyin initials.
            val typed = ClipboardSearch.key(query.text, initialOf).takeIf { it != ClipboardSearch.EMPTY_KEY }
                .orEmpty().replace(" ", "")
            val key = typed + ClipboardSearch.composingInitials(query.composing, initialOf)
            if (key.isEmpty()) return emptyList()
            val word = candidate?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { query.text.trim().lowercase() + it }
            if (word != null) for (entry in entries) wordRank(entry.word, word)?.let { hit(entry, it) }
            val after = if (word != null) CANDIDATE_FIRST else 0
            val wanted = if (query.t9) ClipboardSearch.t9Digits(key) else key
            for (entry in entries) {
                if (entry.initials.isEmpty()) continue
                val initials = if (query.t9) ClipboardSearch.t9Digits(entry.initials) else entry.initials
                initialsRank(initials, wanted)?.let { hit(entry, it + after) }
            }
        }
        return best.entries.sortedWith(compareBy({ it.value }, { position[it.key] ?: Int.MAX_VALUE }))
            .take(limit).map { it.key }
    }

    /** The whole word first, then a word starting with it (or an English word in the name), then anywhere. */
    private fun wordRank(word: String, text: String): Int? = when {
        word == text -> 0
        word.startsWith(text) -> 1
        word.contains(" $text") -> 1
        word.contains(text) -> 3
        else -> null
    }

    private fun initialsRank(initials: String, key: String): Int? = when {
        initials == key -> 0
        initials.startsWith(key) -> 2
        initials.contains(key) -> 4
        else -> null
    }

    companion object {
        const val RESULT_LIMIT = 160
        /** Ranks added to initials matches when the composition's candidate has its own matches. */
        private const val CANDIDATE_FIRST = 5

        /** Variation selectors are not part of an emoji's identity: ❤ and ❤️ are one emoji. */
        fun normalize(emoji: String): String = emoji.replace("️", "").replace("︎", "")

        /**
         * Builds the index from the lines of the emoji table ("开心\t开心 😄 😊": the word, then the
         * word itself again and its emoji) and the panel's emoji, which also give the English names.
         */
        fun build(
            tableLines: Sequence<String>,
            panelEmojis: List<String>,
            initialOf: (Char) -> Char?,
            nameOf: (Int) -> String?,
        ): EmojiSearchIndex {
            val panel = HashMap<String, String>()
            for (emoji in panelEmojis) panel.putIfAbsent(normalize(emoji), emoji)
            val entries = ArrayList<Entry>()
            for (line in tableLines) {
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val word = line.substring(0, tab).trim()
                if (word.isEmpty()) continue
                val emojis = line.substring(tab + 1).split(' ').drop(1)
                    .mapNotNull { panel[normalize(it)] }.distinct()
                if (emojis.isEmpty()) continue
                val initials = ClipboardSearch.key(word, initialOf).takeIf { it != ClipboardSearch.EMPTY_KEY }
                    .orEmpty().replace(" ", "")
                entries += Entry(word.lowercase(), initials, emojis)
            }
            for (emoji in panelEmojis.distinct()) {
                val name = englishName(emoji, nameOf) ?: continue
                entries += Entry(name, "", listOf(emoji))
            }
            return EmojiSearchIndex(entries, panelEmojis, initialOf)
        }

        /**
         * The Unicode names of an emoji's own characters, lowercase ("grinning face"; 👩‍💻 is
         * "woman personal computer"). Joiners, variation selectors, skin tones, flag letters and tag
         * characters have no useful name and are left out; a flag has no English name here.
         */
        fun englishName(emoji: String, nameOf: (Int) -> String?): String? {
            val parts = ArrayList<String>()
            var i = 0
            while (i < emoji.length) {
                val cp = emoji.codePointAt(i)
                i += Character.charCount(cp)
                val skip = cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF ||
                    cp in 0x1F1E6..0x1F1FF || cp in 0xE0020..0xE007F
                if (skip) continue
                nameOf(cp)?.lowercase()?.takeIf { it.isNotBlank() }?.let(parts::add)
            }
            return parts.joinToString(" ").takeIf { it.isNotEmpty() }
        }
    }
}

/** The index for this process: read once, the first time search opens. */
internal object EmojiSearch {
    /** The 雾凇 emoji table in the package (tasks-chinese.gradle.kts keeps only its emoji). */
    const val TABLE_ASSET = "rime_ice/opencc/emoji.txt"
    /**
     * Unicode CLDR 的中文表情名和关键词（tools/emoji/build_emoji_words.py）：雾凇表没有词的表情也搜得到
     * （🌚 搜「月亮」「黑脸」，12-01 群友找不到）。同一格式，接在雾凇表后面。
     */
    const val CLDR_ASSET = "emoji/emoji_words_zh.tsv"

    @Volatile private var cached: EmojiSearchIndex? = null

    suspend fun index(context: Context): EmojiSearchIndex = cached ?: withContext(Dispatchers.Default) {
        synchronized(this@EmojiSearch) {
            cached ?: run {
                val panel = EmojiData.drawableCategories.flatMap { it.emojis }
                val lines = listOf(TABLE_ASSET, CLDR_ASSET).flatMap { asset ->
                    runCatching {
                        context.applicationContext.assets.open(asset).bufferedReader().use { it.readLines() }
                    }.getOrDefault(emptyList())
                }
                EmojiSearchIndex.build(lines.asSequence(), panel, AndroidPinyinInitials::initialOf) { cp ->
                    runCatching { Character.getName(cp) }.getOrNull()
                }.also { cached = it }
            }
        }
    }
}

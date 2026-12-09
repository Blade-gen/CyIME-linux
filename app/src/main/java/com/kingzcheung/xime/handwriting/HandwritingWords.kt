package com.kingzcheung.xime.handwriting

import android.content.Context
import com.kingzcheung.xime.association.LearningLexicon

/**
 * 手写连写两个字时，用词库里的两字词把「是词的那个组合」排到前面（号砂 → 号码）。
 * 词表和打字学词用的同一份（[LearningLexicon.DICTIONARY]，打包时从内置词库生成，约 8 万个两字词，300 多 KB）。
 *
 * 12-07 评测（训练后才来的 324 人的 2846 个两字词）：首选 37.0→43.6%；单字一条不动（只在首选是两个字、又不成词时才换）。
 */
internal object HandwritingWords {
    @Volatile private var words: IntArray? = null

    /** 后台调一次；读不到时一直当没有词表（不换顺序）。 */
    fun load(context: Context) {
        if (words != null) return
        words = try {
            LearningLexicon.readDictionary(context.applicationContext.assets.open(LearningLexicon.DICTIONARY))
        } catch (_: Exception) {
            IntArray(0)
        }
    }

    fun contains(word: String): Boolean {
        val loaded = words ?: return false
        return contains(loaded, word)
    }

    internal fun contains(sorted: IntArray, word: String): Boolean {
        if (word.length != 2 || word[0] !in '一'..'鿿' || word[1] !in '一'..'鿿') return false
        return sorted.binarySearch(((word[0] - '一') shl 16) or word[1].code) >= 0
    }

    /** 首选是两个汉字、但不成词时，把束里第一个成词的两字组合提到首位（原首选排第二）。 */
    fun preferWord(phrases: List<String>, isWord: (String) -> Boolean): List<String> {
        val first = phrases.firstOrNull() ?: return phrases
        if (first.length != 2 || isWord(first)) return phrases
        val index = phrases.indexOfFirst { it.length == 2 && isWord(it) }
        if (index <= 0) return phrases
        return listOf(phrases[index]) + phrases.filterIndexed { i, _ -> i != index }
    }
}

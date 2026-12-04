package com.kingzcheung.xime.association

import java.io.Reader

/** 产品语料中的整词搭配。只补充同样具体或更长的上文，不以末尾两个字盖过完整词。 */
internal class DomainContinuations private constructor(
    private val rows: Map<String, List<AssociationCandidate>>,
    private val words: Set<String>,
) {
    fun knows(word: String) = word in words

    fun merge(scores: MutableMap<String, Float>, context: String, minimumLength: Int) {
        for (n in minOf(4, context.length) downTo maxOf(2, minimumLength)) {
            val row = rows[context.takeLast(n)] ?: continue
            for (item in row) {
                // 领域文本不是用户打字，不能把在不同词表里重复出现的同一证据多加几次。
                val prior = item.score * (NgramFusionEngine.USER_WEIGHT / 2)
                if (prior > (scores[item.text] ?: 0f)) scores[item.text] = prior
            }
            return
        }
    }

    companion object {
        const val ASSET = "rime_chinese/cyime_word_pairs.tsv"

        fun read(reader: Reader): DomainContinuations {
            val rows = HashMap<String, MutableList<AssociationCandidate>>()
            val words = HashSet<String>()
            reader.buffered().forEachLine { line ->
                if (line.isBlank() || line.startsWith('#')) return@forEachLine
                val fields = line.split('\t')
                // 与九键解码共用词对，末列是按键串。上屏后只按已确认的汉字查表。
                require(fields.size == 4 || fields.size == 5)
                val (left, right) = fields
                require(left.length in 2..4 && right.length in 2..4 &&
                    left.all { it in '一'..'鿿' } && right.all { it in '一'..'鿿' })
                val count = fields[2].toInt()
                val total = fields[3].toInt()
                require(count in 1..total)
                val row = rows.getOrPut(left) { mutableListOf() }
                require(row.none { it.text == right })
                // 样本少时，不能让只出现过一次的词因为占比 100% 而排到高频接续前。
                row += AssociationCandidate(right, count / (total + NgramFusionEngine.USER_CONFIDENCE_EVENTS))
                words += left
                words += right
            }
            return DomainContinuations(rows, words)
        }
    }
}

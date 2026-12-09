package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.glide.GlideContextScorer
import com.kingzcheung.xime.speech.WordLanguageModel

/**
 * 手写过一遍词组模型（rime/t9_ngram.lm，打字整句用的那份），并看光标前已上屏的字（前文）。
 *
 * 以前手写只看笔迹像不像和单字常用度，前面写了什么一概不管：「我们明天」后面写「见」，形近的「贝」照样可能排第一；
 * 连写几个字也只把每个字的概率相乘。现在候选的分 = 笔迹分（ln 概率之和）+ [WEIGHT] ×（词组模型给这串字的分
 * − 每个字单独的分）：
 * - 有前文时是 ln P(这串字 | 前文) − Σ ln P(单字)，即「放在这句话后面比单独出现更像话多少」；
 * - 没有前文时是这串字连起来比拆开更像话多少（两字成词、搭配顺的往前）；
 * - 一个字、又没有前文时恒为 0：单字的常用度排序原样不动。
 * 只重排笔迹分不低于首选 − [CLOSE] 的候选（笔迹明显更像的字不会被语言换掉）。
 *
 * 12-07 离线评测（训练后才来的人的真人笔迹，前文取自评测专用的真实句子；按书写人分两半，一半选参数一半复核）：
 * 见 /mnt/project-files/sentence-model-1207/README.md。
 */
internal class HandwritingSentenceRank(private val lm: WordLanguageModel, left: String?) {
    private val scorer = GlideContextScorer(lm, left)

    /** [beam]：（候选文字, 笔迹分 = 各字 ln 概率之和），按笔迹分从高到低。返回重排后的文字。 */
    fun rank(beam: List<Pair<String, Double>>): List<String> {
        if (beam.size < 2) return beam.map { it.first }
        val top = beam.first().second
        val (close, rest) = beam.partition { it.second >= top - CLOSE }
        if (close.size < 2) return beam.map { it.first }
        val ranked = close.map { (text, score) -> text to score + WEIGHT * gain(text) }
            .sortedByDescending { it.second }
        return ranked.map { it.first } + rest.map { it.first }
    }

    /** 词组模型给 [text] 加的分（见类说明）；不是汉字串时为 0。 */
    internal fun gain(text: String): Double {
        if (text.isEmpty() || !text.all(::isHan)) return 0.0
        val alone = text.sumOf { scorer.alone(it.toString()) }
        return if (scorer.usable) scorer.score(text) - alone
        else if (text.length < 2) 0.0
        else scorer.alone(text) - alone
    }

    companion object {
        /** 词组模型分的分量（评测选参数那一半上定的，0.3–0.5 结果相近，0.3 改错最少）。 */
        const val WEIGHT = 0.3
        /** 笔迹分比首选低这么多（ln）以上的候选不参与重排。 */
        const val CLOSE = 5.0

        private fun isHan(c: Char) = c in '一'..'鿿' || c in '㐀'..'䶿'
    }
}

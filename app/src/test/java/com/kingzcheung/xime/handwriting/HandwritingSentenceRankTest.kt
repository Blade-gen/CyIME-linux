package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import com.kingzcheung.xime.speech.WordLanguageModel
import com.kingzcheung.xime.ui.keyboard.HandwritingCandidateQueue
import org.junit.Assert.assertEquals
import org.junit.Test

class HandwritingSentenceRankTest {
    /** 小词组模型：每个词单独 −8；「明天 见」「号 码→号码」这样的搭配另给高分，其余接续按单独分再扣 2。 */
    private val lm = object : WordLanguageModel {
        val words = listOf("我们", "明天", "见", "贝", "我", "们", "明", "天", "号", "码", "砂", "号码")
        val pairs = mapOf(("明天" to "见") to -1.0)
        override fun id(text: String) = words.indexOf(text)
        override fun unigram(id: Int) = when { id < 0 -> -15.0; words[id] == "号码" -> -9.0; else -> -8.0 }
        override fun bigram(history: Int, word: Int): Double {
            if (history >= 0 && word >= 0) pairs[words[history] to words[word]]?.let { return it }
            return unigram(word) - 2.0
        }
        override fun trigram(history2: Int, history: Int, word: Int) = bigram(history, word)
    }

    @Test fun `有前文时按前文把像话的字排前`() {
        val rank = HandwritingSentenceRank(lm, "我们明天")
        assertEquals(listOf("见", "贝"), rank.rank(listOf("贝" to -0.1, "见" to -0.5)))
    }

    @Test fun `一个字又没有前文时顺序不变`() {
        assertEquals(listOf("贝", "见"), HandwritingSentenceRank(lm, null).rank(listOf("贝" to -0.1, "见" to -0.5)))
        assertEquals(listOf("贝", "见"), HandwritingSentenceRank(lm, "abc，").rank(listOf("贝" to -0.1, "见" to -0.5)))
    }

    @Test fun `笔迹差太多的候选不被语言换上来`() {
        val rank = HandwritingSentenceRank(lm, "我们明天")
        assertEquals(listOf("贝", "见"), rank.rank(listOf("贝" to -0.1, "见" to -0.1 - HandwritingSentenceRank.CLOSE - 0.5)))
    }

    @Test fun `没有前文时连写的字成词的排前`() {
        val rank = HandwritingSentenceRank(lm, null)
        assertEquals(listOf("号码", "号砂"), rank.rank(listOf("号砂" to -0.4, "号码" to -0.9)))
    }

    @Test fun `候选队列按前文排序，每轮读一次前文`() {
        var reads = 0
        val queue = HandwritingCandidateQueue(
            sentenceRank = { left -> HandwritingSentenceRank(lm, left) },
            leftContext = { reads++; "我们明天" },
        )
        fun seg(vararg c: Pair<String, Float>) = Segment(0, 1, c.map { HandwritingCandidate(it.first, it.second) })
        queue.append(listOf(seg("贝" to .6f, "见" to .4f)))
        assertEquals("见", queue.candidates.first())
        queue.preview(listOf(seg("贝" to .6f, "见" to .4f)))
        assertEquals(1, reads)
        queue.clear()
        queue.append(listOf(seg("贝" to .6f, "见" to .4f)))
        assertEquals(2, reads)
        // 没装模型：照旧按笔迹
        val plain = HandwritingCandidateQueue()
        plain.append(listOf(seg("贝" to .6f, "见" to .4f)))
        assertEquals("贝", plain.candidates.first())
    }
}

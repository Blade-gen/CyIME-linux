package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment
import com.kingzcheung.xime.ui.keyboard.HandwritingCandidateQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandwritingWordsTest {
    private fun code(w: String) = ((w[0] - '一') shl 16) or w[1].code
    private val dict = listOf("号码", "成立", "一样").map(::code).sorted().toIntArray()
    private val isWord: (String) -> Boolean = { HandwritingWords.contains(dict, it) }

    @Test fun `查两字词表`() {
        assertTrue(isWord("号码"))
        assertFalse(isWord("号砂"))
        assertFalse(isWord("号"))
        assertFalse(isWord("ab"))
    }

    @Test fun `首选两字不成词时把成词的组合提前`() {
        assertEquals(listOf("号码", "号砂", "号吗"), HandwritingWords.preferWord(listOf("号砂", "号吗", "号码"), isWord))
        // 首选已经成词、一个字、或束里没有词：不动
        assertEquals(listOf("一样", "一洋"), HandwritingWords.preferWord(listOf("一样", "一洋"), isWord))
        assertEquals(listOf("砂", "码"), HandwritingWords.preferWord(listOf("砂", "码"), isWord))
        assertEquals(listOf("号砂", "号吗"), HandwritingWords.preferWord(listOf("号砂", "号吗"), isWord))
    }

    @Test fun `候选队列按词表排序`() {
        fun seg(vararg c: Pair<String, Float>) = Segment(0, 1, c.map { HandwritingCandidate(it.first, it.second) })
        val queue = HandwritingCandidateQueue(isWord)
        queue.append(listOf(seg("号" to .9f), seg("砂" to .6f, "码" to .3f)))
        assertEquals(listOf("号码", "号砂"), queue.candidates.take(2))
        val plain = HandwritingCandidateQueue()
        plain.append(listOf(seg("号" to .9f), seg("砂" to .6f, "码" to .3f)))
        assertEquals("号砂", plain.candidates.first())
    }
}

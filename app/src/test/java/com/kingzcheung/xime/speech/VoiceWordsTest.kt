package com.kingzcheung.xime.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceWordsTest {
    /** 只认得「我们」「其中」「原神」三个词的词组模型。 */
    private val model = object : WordLanguageModel {
        val words = listOf("我们" to -5.6, "其中" to -10.4, "原神" to -13.2)
        override fun id(text: String) = words.indexOfFirst { it.first == text }
        override fun unigram(id: Int) = words[id].second
        override fun bigram(history: Int, word: Int) = 0.0
        override fun trigram(history2: Int, history: Int, word: Int) = 0.0
    }

    @Test fun commonWordsAndNonHanzi_areLeftOut_userWordsFirst() {
        val got = VoiceWords.select(
            sequenceOf("我们", "烟绯", "原神", "其中", "a卡", "丹", "七个字的长词啊", "丹恒"),
            sequenceOf("丹恒", "刻晴", "其中"), model)
        assertEquals(listOf("烟绯" to true, "原神" to true, "丹恒" to true, "刻晴" to false), got.map { it.text to it.user })
    }

    @Test fun withoutModel_onlyShapeAndLimitsApply() {
        val user = (0 until VoiceWords.MAX_USER + 5).map { "词" + ('一' + it % 20) + ('甲' + it / 20) }.asSequence()
        val got = VoiceWords.select(user + sequenceOf("我们"), emptySequence(), null)
        assertEquals(VoiceWords.MAX_USER, got.size)
        assertTrue(got.all { it.user })
    }

    @Test fun transducerHotwords_spaceSeparatedCharsWithScore() {
        val text = VoiceWords.transducerHotwords(listOf(VoiceWords.Word("烟绯", true), VoiceWords.Word("刻晴", false)))
        assertEquals("烟 绯 :2.0\n刻 晴 :1.5", text)
    }

    @Test fun learnedWords_recentFirst_needTwoCommits() {
        val rows = sequenceOf(
            "# Rime user dictionary",
            "yan fei\t烟绯\tc=5 d=1.2 t=300",
            "ke qing\t刻晴\tc=2 d=1 t=900",
            "wo men\t我们\tc=40 d=3 t=900",
            "dan heng\t丹恒\tc=1 d=1 t=1000",
            "a\t啊\tc=9 d=1 t=1000",
            "ni hao shi jie a\t你好世界啊啊啊\tc=3 d=1 t=1000",
            "yan fei\t烟绯\tc=-1 d=0 t=100",
        )
        assertEquals(listOf("我们", "刻晴", "烟绯"), VoiceWords.learnedWords(rows))
    }

    @Test fun cellWords_skipHeader_sortByWeight() {
        val lines = sequenceOf("# 注释", "---", "name: x", "...", "安柏\tan bo\t600", "可莉\tke li\t3750", "Q版\tq ban\t9999", "", "迪卢克\tdi lu ke")
        assertEquals(listOf("可莉", "安柏", "迪卢克"), VoiceWords.cellWords(lines))
        assertEquals(listOf("可莉"), VoiceWords.cellWords(sequenceOf("可莉\tke li\t1")))
    }
}

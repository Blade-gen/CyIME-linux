package com.kingzcheung.xime.association

import org.junit.Assert.*
import org.junit.Test

/** 群友 12-02「我都是词组和词组打的句子，记不住词组的组合」：一个词后面常接的词要整词学、整词联想。 */
class TypedPhraseTableTest {
    @Test fun onlyHanWordsFollowedByAWordOfTwoOrMoreCharactersAreLearned() {
        assertTrue(TypedPhraseTable.learns("明天", "开会"))
        assertTrue(TypedPhraseTable.learns("我", "想去"))
        // 后一段一个字：字和字的接续由二元组记，不重复加分。
        assertFalse(TypedPhraseTable.learns("明天", "去"))
        assertFalse(TypedPhraseTable.learns("", "开会"))
        assertFalse(TypedPhraseTable.learns("明天，", "开会"))
        assertFalse(TypedPhraseTable.learns("ok", "开会"))
        assertFalse(TypedPhraseTable.learns("明天", "开会了吗你们到底去"))  // 九个字：整句，不算词组
        assertTrue(TypedPhraseTable.learns("𠮷野家", "牛丼饭"))         // 扩展区汉字按一个字算
    }

    @Test fun longestLearnedWordAtTheEndOfTheContextWins() {
        val table = TypedPhraseTable()
        repeat(3) { table.record("明天", "开会") }
        table.record("明天", "见面")
        table.record("天", "气好")
        val prediction = table.predict("我们明天")
        assertEquals(listOf("开会", "见面"), prediction.words.map { it.first })
        assertEquals(.75f, prediction.words.first().second, 1e-6f)
        assertEquals(4L, prediction.observations)
        // 没有更长的词时退到更短的结尾。
        assertEquals(listOf("气好"), table.predict("今天").words.map { it.first })
        assertEquals(TypedPhraseTable.Prediction.EMPTY, table.predict("后来"))
        assertEquals(1, table.predict("我们明天", topK = 1).words.size)
    }

    @Test fun entriesRoundTripThroughReplace() {
        val table = TypedPhraseTable()
        table.record("明天", "开会", 2)
        table.record("我们", "一起", 5)
        val copy = TypedPhraseTable().apply { replaceWith(table.entries()) }
        assertEquals(table.entries().toSet(), copy.entries().toSet())
        assertEquals(2, copy.size)
    }
}

package com.kingzcheung.xime.association

import org.junit.Assert.*
import org.junit.Test

/** 群友 12-02「我都是词组和词组打的句子，记不住词组的组合」：一个词后面常接的词要整词学、整词联想。 */
class TypedPhraseTableTest {
    @Test fun dictionaryCompoundKeepsItsOuterBoundaryAndLearnsBothKnownHalvesOnce() {
        val terms = setOf("年度", "绩效考核", "绩效", "考核", "结果")
        fun pairs(dictionary: Set<String>) = TypedPhraseTable.withinCommit(
            "年度绩效考核结果", terms::contains, dictionary::contains,
        )
        val outer = listOf("年度" to "绩效考核", "绩效考核" to "结果", "年度绩效考核" to "结果")
        assertEquals(outer, pairs(setOf("绩效")))
        assertEquals(listOf("绩效" to "考核") + outer, pairs(terms))
    }

    @Test fun segmentationNeverJoinsAcrossUnknownWordsOrSeparators() {
        val known = setOf("智能", "联想", "我们", "明天", "开会")
        fun pairs(text: String) = TypedPhraseTable.withinCommit(text, known::contains)
        assertEquals(listOf("我们" to "明天", "明天" to "开会", "我们明天" to "开会", "智能" to "联想"), pairs("我们明天开会，智能联想"))
        for (text in listOf("智能，联想", "智能 联想", "智能X联想", "智能1联想", "智能🔑联想", "智能甲联想", "智能联想".repeat(80))) {
            assertTrue(text, pairs(text).isEmpty())
        }
    }

    @Test fun legacyTwoStepEvidenceIsBoundedByBothCountsAndMustBeUnambiguous() {
        val trie = NgramTrie()
        trie.insert(listOf("智", "能", "联"), 8)
        assertNull(trie.likelySecond("智能", "联"))
        trie.insert(listOf("能", "联", "想"), 2)
        assertEquals("想" to .25f, trie.likelySecond("智能", "联"))
        trie.insert(listOf("能", "联", "动"), 2)
        assertNull(trie.likelySecond("智能", "联"))
        assertNull(trie.likelySecond("能", "联"))
        assertNull(trie.likelySecond("并能", "联"))
    }

    @Test fun domainPriorsAreSmoothedAndNeverStackOrOverrideLongerMatches() {
        val table = DomainContinuations.read("智能\t联想\t2\t8\t9446364542694264\n智能\t家居\t6\t8\n".reader())
        val scores = mutableMapOf("家居" to .4f)
        table.merge(scores, "人工智能", 4)
        assertEquals(mapOf("家居" to .4f), scores)
        repeat(2) { table.merge(scores, "智能", 2) }
        assertEquals(.4f, scores.getValue("家居"), 1e-6f)
        assertEquals(.075f * 2 / 16, scores.getValue("联想"), 1e-6f)
    }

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

    @Test fun oneOffContextKeepsEstablishedHabitsAndRepeatedContextSeparatesThem() {
        val table = TypedPhraseTable()
        table.record("明天", "开会", 8)
        table.record("学校明天", "放假")
        assertEquals("开会", table.predict("学校明天").words.first().first)
        table.record("学校明天", "放假")
        assertEquals("放假", table.predict("我们学校明天").words.first().first)
        assertEquals(2L, table.predict("我们学校明天").observations)
        assertEquals("开会", table.predict("我们公司明天").words.first().first)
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

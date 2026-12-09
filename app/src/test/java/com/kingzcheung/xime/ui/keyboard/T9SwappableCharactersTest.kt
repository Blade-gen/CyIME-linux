package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 九键长按卡片上能点的字（他 12-07「九键也能长按换字」）：只给汉字，位置是首选里的 UTF-16 下标。 */
class T9SwappableCharactersTest {
    private fun chars(sentence: String) = t9SwappableCharacters(sentence).map { sentence.substring(it.first, it.last + 1) }

    @Test fun everyHanCharacterOfASentenceCanBeSwapped() {
        assertEquals(listOf(0..0, 1..1), t9SwappableCharacters("明天"))
        assertEquals(listOf("我", "们", "明", "天", "开", "会"), chars("我们明天开会"))
        assertEquals(listOf("他"), chars("他"))
    }

    @Test fun lettersDigitsPunctuationAndSupplementaryCharactersAreSkipped() {
        assertEquals(emptyList<String>(), chars("ok"))
        assertEquals(listOf("号"), chars("3号"))
        assertEquals(listOf("好"), chars("好！"))
        // 𠮷 占两个 char，九键按字换读音只认一个 char 的字；后面的字下标照样对。
        val sentence = "𠮷野家"
        assertEquals(listOf(2..2, 3..3), t9SwappableCharacters(sentence))
        assertEquals(listOf("野", "家"), chars(sentence))
    }
}

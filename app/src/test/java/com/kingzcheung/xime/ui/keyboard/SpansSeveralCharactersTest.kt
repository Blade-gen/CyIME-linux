package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 九键上拖改字：补充平面的生僻字占两个 char，仍按一个字走单字改（12-04 审查）。 */
class SpansSeveralCharactersTest {
    @Test fun supplementaryCharacterIsOneCharacter() {
        val sentence = "吉𠮷祥" // 吉𠮷祥
        assertFalse(spansSeveralCharacters(sentence, 1, 3))
        assertTrue(spansSeveralCharacters(sentence, 0, 3))
        assertFalse(spansSeveralCharacters("你好", 0, 1))
        assertTrue(spansSeveralCharacters("你好", 0, 2))
    }

    @Test fun withoutTheSentenceFallsBackToLength() {
        assertTrue(spansSeveralCharacters(null, 1, 3))
    }
}

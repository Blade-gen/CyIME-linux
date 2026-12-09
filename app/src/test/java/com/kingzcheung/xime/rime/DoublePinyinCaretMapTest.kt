package com.kingzcheung.xime.rime

import com.kingzcheung.xime.settings.DoublePinyinScheme
import org.junit.Assert.*
import org.junit.Test

class DoublePinyinCaretMapTest {
    private val flypy = DoublePinyinScheme.FLYPY

    @Test fun fullPinyinShownInTheInputBoxMapsToTheDoublePinyinKeys() {
        val map = DoublePinyinCaretMap.build("shuang'pin", "ulpb", flypy)!!
        // Tapping after shuang (on either side of the separator) puts the caret after ul.
        assertEquals(0, map.rawOffset(0))
        assertEquals(2, map.rawOffset(6))
        assertEquals(2, map.rawOffset(7))
        assertEquals(4, map.rawOffset(10))
        // After sh: between the initial key and the final key.
        assertEquals(1, map.rawOffset(2))
        assertEquals(1, map.rawOffset(3))
        assertEquals(2, map.rawOffset(5))
        // And back: the visible caret goes right after the syllable it follows.
        assertEquals(0, map.displayOffset(0))
        assertEquals(2, map.displayOffset(1))
        assertEquals(6, map.displayOffset(2))
        assertEquals(8, map.displayOffset(3))
        assertEquals(10, map.displayOffset(4))
    }

    @Test fun keysEchoedAfterTheCaretAndBareInitialsMapOneByOne() {
        val echoed = DoublePinyinCaretMap.build("shuang'pb", "ulpb", flypy)!!
        assertEquals(6, echoed.displayOffset(2))
        assertEquals(8, echoed.displayOffset(3))
        assertEquals(3, echoed.rawOffset(8))
        // ul deleted at the caret: u alone reads sh.
        val bare = DoublePinyinCaretMap.build("sh'pin", "upb", flypy)!!
        assertEquals(2, bare.displayOffset(1))
        assertEquals(1, bare.rawOffset(2))
        assertEquals(3, bare.rawOffset(6))
        assertNotNull(DoublePinyinCaretMap.build("shuang'p", "ulp", flypy))
    }

    @Test fun zeroInitialSyllablesAndTypedSeparatorsKeepTheirKeys() {
        val map = DoublePinyinCaretMap.build("ang'shuang", "ahul", flypy)!!
        assertEquals(2, map.rawOffset(3))
        assertEquals(3, map.displayOffset(2))
        val a = DoublePinyinCaretMap.build("a'ni", "aani", flypy)!!
        assertEquals(2, a.rawOffset(1))
        val typed = DoublePinyinCaretMap.build("shuang'pin", "ul'pb", flypy)!!
        assertEquals(2, typed.rawOffset(6))
        assertEquals(3, typed.rawOffset(7))
        assertEquals(6, typed.displayOffset(2))
        assertEquals(5, typed.rawOffset(10))
    }

    @Test fun otherSchemesUseTheirOwnKeys() {
        val scheme = DoublePinyinScheme.BUILTINS.first { it.id == DoublePinyinScheme.ZIRANMA_ID }
        val keys = scheme.code("shuang")!! + scheme.code("pin")!!
        val map = DoublePinyinCaretMap.build("shuang'pin", keys, scheme)!!
        assertEquals(2, map.rawOffset(6))
        if (keys != "ulpb") assertNull(DoublePinyinCaretMap.build("shuang'pin", "ulpb", scheme))
    }

    @Test fun anUnrelatedDisplayIsNotGuessed() {
        assertNull(DoublePinyinCaretMap.build("ni'hao", "ulpb", flypy))
        assertNull(DoublePinyinCaretMap.build("shuang", "ulpb", flypy))
        assertNull(DoublePinyinCaretMap.build("shuang'pin'ni", "ulpb", flypy))
    }
    // 11-19 平板：小鹤双拼编辑栏 woxlvidcvegewftidedaaj，点在 ge 的 g、e 中间选「我想知道这个」，
    // 后面从 e 开始重新切成 ew fen id……拼音条成了乱码。光标落到音节分界才对。
    @Test fun aTapInsideADoublePinyinSyllableLandsOnItsBoundary() {
        val raw = "woxlvidcvegewftidedaaj"
        val reading = "wo'xiang'zhi'dao'zhe'ge'wen'ti'de'da'an"
        assertEquals(12, snapDoublePinyinCaret(raw, reading, flypy, 11))
        assertEquals(10, snapDoublePinyinCaret(raw, reading, flypy, 10))
        assertEquals(10, snapDoublePinyinCaret(raw, reading, flypy, 11, direction = -1))
        assertEquals(12, snapDoublePinyinCaret(raw, reading, flypy, 11, direction = 1))
        assertEquals(0, snapDoublePinyinCaret(raw, reading, flypy, 0))
        assertEquals(raw.length, snapDoublePinyinCaret(raw, reading, flypy, raw.length))
        // Keys shown as typed (全拼显示关着) and keys echoed after the caret pair up two by two.
        assertEquals(4, snapDoublePinyinCaret("woxlvidc", "wo xl vi dc", flypy, 3))
        assertEquals(6, snapDoublePinyinCaret("woxlvidc", "wo'xiang vidc", flypy, 5))
        // A lone last key (just an initial) and readings that don't line up leave the caret alone.
        assertEquals(5, snapDoublePinyinCaret("woxlv", "wo'xiang'zh", flypy, 5))
        assertEquals(3, snapDoublePinyinCaret("woxl", "", flypy, 3))
        // Separators the user typed are boundaries on both sides.
        assertEquals(3, snapDoublePinyinCaret("wo'xl", "wo'xiang", flypy, 3))
    }

    // GitHub #615：九键自然码双拼，读音是全拼，一个字两个键。编辑条要显示双拼键字母，一个字母对一个数字键。
    private val ziranma = DoublePinyinScheme.ZIRANMA
    private fun keysOf(letters: String) = letters.filter { it != '\'' }.map(::t9KeyOf).joinToString("")
    // FlypyReading.kt 有同名的显示用函数（非空方案）；编辑条那个收可空方案，这里按可空类型调用才落到编辑条的实现。
    private fun editKeys(keys: String, reading: String, scheme: DoublePinyinScheme?) = t9DoublePinyinKeys(keys, reading, scheme)

    @Test fun nineKeyDoublePinyinCodesShownAsIs() {
        // 平板 12-04：「双拼编码显示全拼」关时读音就是双拼码，开时是全拼，两种都要落到同一串双拼键。
        val keys = "7484994384839433"
        assertEquals("qi'ui'xy'ge'ui've'yh'de", editKeys(keys, "qi'ui'xy'ge'ui've'yh'de", ziranma))
        assertEquals("qi'ui'xy'ge'ui've'yh'de", editKeys(keys, "qi shi xing ge shi zhe yang de", ziranma))
        assertEquals(keys, keysOf(editKeys(keys, "qi shi xing ge shi zhe yang de", ziranma)!!))
    }

    @Test fun nineKeyDoublePinyinReadingBecomesOneLetterPerKey() {
        val letters = listOf("qi", "shi", "ying", "gai", "shi", "zhe", "yang", "de").joinToString("'") { ziranma.code(it)!! }
        val keys = keysOf(letters)
        assertEquals(16, keys.length)
        val shown = editKeys(keys, "qi shi ying gai shi zhe yang de", ziranma)
        assertEquals(letters, shown)
        // 一个字母一个键：删光标前的键、插键时按字母换回的数字就是原来按的键（以前 shi 换回 744，多出键）。
        assertEquals(keys, keysOf(shown!!))
        assertEquals(keys.length, codeKeysBefore(shown, shown.length))
    }

    @Test fun nineKeyDoublePinyinKeepsEchoedDigitsAndAHalfSyllable() {
        val qi = ziranma.code("qi")!!
        val shi = ziranma.code("shi")!!
        // 光标后 Rime 原样回显的数字照抄。
        val echoed = keysOf(qi) + keysOf(shi)
        assertEquals("$qi'" + keysOf(shi), editKeys(echoed, "qi " + keysOf(shi), ziranma))
        // 最后只按了一个键：取那个字的第一个键。
        val half = keysOf(qi) + keysOf(shi).take(1)
        assertEquals("$qi'" + shi.take(1), editKeys(half, "qi shi", ziranma))
        // 对不上（读音的键和按的键不同、按键里有字母）时不换。
        assertNull(editKeys(keysOf(qi), "shi", ziranma))
        assertNull(editKeys("q4", "qi", ziranma))
        assertNull(editKeys(keysOf(qi), "qi", null))
    }

    @Test fun nineKeyDoublePinyinCaretSnapsToSyllableBoundaries() {
        val text = "qi'ui'yy"
        assertEquals(0, snapT9DoublePinyinCaret(text, 0))
        // 点在 ui 两个键中间：一样近取后面（ui 后），往前取 ui 前。
        assertEquals(5, snapT9DoublePinyinCaret(text, 4))
        assertEquals(3, snapT9DoublePinyinCaret(text, 4, -1))
        assertEquals(text.length, snapT9DoublePinyinCaret(text, 7, 1))
        // 只显示数字时两个键一组。
        assertEquals(2, snapT9DoublePinyinCaret("7484", 1, 1))
        assertEquals(0, snapT9DoublePinyinCaret("7484", 1, -1))
        assertEquals(4, snapT9DoublePinyinCaret("7484", 4))
        // 编辑条上画成空格的自动分割（不在缓冲里）也是字的分界（12-06）。
        assertEquals(4, snapT9DoublePinyinCaret("vedvma", 3, 0, listOf(2, 4)))
        assertEquals(2, snapT9DoublePinyinCaret("vedvma", 3, -1, listOf(2, 4)))
        assertEquals(2, snapT9DoublePinyinCaret("ve'dvma", 2, 0, listOf(4)))
    }
}

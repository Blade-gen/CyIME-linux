package com.kingzcheung.xime.contacts

import com.kingzcheung.xime.settings.DoublePinyinScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactIndexTest {
    /** 同 assets/handwriting/hanzi_pinyin.tsv 的写法：带声调，多音字用 / 隔开。 */
    private val table = mapOf(
        '张' to "zhāng", '三' to "sān", '曾' to "céng/zēng", '小' to "xiǎo", '明' to "míng",
        '欧' to "ōu", '阳' to "yáng", '乐' to "lè/yuè", '吕' to "lǚ", '布' to "bù", '王' to "wáng", '伟' to "wěi",
        '诸' to "zhū", '葛' to "gě", '亮' to "liàng", '章' to "zhāng", '叁' to "sān",
    )
    private fun readings(cp: Int): String? = table[cp.toChar()]

    private fun index(vararg names: String) = ContactIndex.build(names.toList(), ::readings)

    private val flypy = ContactIndex.Keys(double = DoublePinyinScheme.FLYPY::code)

    @Test fun fullPinyinFindsTheName() {
        val idx = index("张三")
        assertEquals("张三", idx.lookup("zhangsan").single().name)
        assertTrue(idx.lookup("zhangsa").isEmpty())
        assertTrue(idx.lookup("zs").isEmpty())
    }

    @Test fun surnameReadingComesFirstButDictionaryReadingsStay() {
        val idx = index("曾小明", "乐乐")
        assertEquals("曾小明", idx.lookup("zengxiaoming").single().name)
        assertEquals("曾小明", idx.lookup("cengxiaoming").single().name)
        assertEquals("乐乐", idx.lookup("lele").single().name)
        assertEquals("乐乐", idx.lookup("yueyue").single().name)
    }

    @Test fun initialsOnlyForThreeCharactersOrMore() {
        val idx = index("欧阳小明", "王伟")
        assertEquals("欧阳小明", idx.lookup("oyxm").single().name)
        assertTrue(idx.lookup("ww").isEmpty())
        assertEquals("王伟", idx.lookup("wangwei").single().name)
    }

    @Test fun umlautIsTypedAsV() {
        assertEquals("吕布", index("吕布").lookup("lvbu").single().name)
    }

    @Test fun nineKeysUseTheDigitsAndThePinyinShownInThePreedit() {
        val t9 = index("张三", "欧阳小明").keyed(ContactIndex.Keys(layout = ContactIndex.T9))
        assertEquals("张三", t9.lookup("94264726").single().name)
        assertEquals("张三", t9.lookup("94264'726").single().name)
        assertEquals("欧阳小明", t9.lookup("6996").single().name)
        assertTrue(t9.lookup("9426").isEmpty())
    }

    @Test fun fourteenKeysMatchPairKeysAndSwipedLetters() {
        val k14 = index("张三", "诸葛亮").keyed(ContactIndex.Keys(layout = ContactIndex.MERGED14))
        // z h a n g s a n → zx gh as bn gh as as bn
        assertEquals("张三", k14.lookup("ZGABGAAB").single().name)
        // 长按选的精确字母和点按的合并键混着打也认。
        assertEquals("张三", k14.lookup("zhABGsAn").single().name)
        assertEquals("诸葛亮", k14.lookup("ZGUGElUABG").single().name)
        assertEquals("诸葛亮", k14.lookup("ZGl").single().name)
    }

    @Test fun doublePinyinUsesTheSchemeKeys() {
        val idx = index("张三", "欧阳小明", "曾小明", "吕布", "诸葛亮")
        val sp = idx.keyed(flypy)
        // 小鹤：zhang = vh，san = sj。
        assertEquals("张三", sp.lookup("vhsj").single().name)
        assertEquals("张三", sp.lookup("vh'sj").single().name)
        assertTrue(sp.lookup("zhangsan").isEmpty())
        // ou 是零声母两键 ou，yang = yh，xiao = xn，ming = mk。
        assertEquals("欧阳小明", sp.lookup("ouyhxnmk").single().name)
        // 首字母是每个字的第一键：诸葛亮 zhu ge liang → v g l。
        assertEquals("欧阳小明", sp.lookup("oyxm").single().name)
        assertEquals("诸葛亮", sp.lookup("vgl").single().name)
        assertEquals("曾小明", sp.lookup("zgxnmk").single().name)
        assertEquals("吕布", sp.lookup("lvbu").single().name)
    }

    @Test fun doublePinyinOnNineAndFourteenKeys() {
        val idx = index("张三")
        val t9 = idx.keyed(ContactIndex.Keys(double = DoublePinyinScheme.FLYPY::code, layout = ContactIndex.T9))
        assertEquals("张三", t9.lookup("8475").single().name)
        val k14 = idx.keyed(ContactIndex.Keys(double = DoublePinyinScheme.FLYPY::code, layout = ContactIndex.MERGED14))
        assertEquals("张三", k14.lookup("CGAJ").single().name)
    }

    @Test fun customMergedLayoutEncodesBothSides() {
        // 自建布局：zx 一键（点按送 z），sd 一键（点按送 s）。
        val encode: (String) -> String? = { text -> text.lowercase().map { if (it == 'x') 'z' else if (it == 'd') 's' else it }.joinToString("") }
        val keyed = index("张三").keyed(ContactIndex.Keys(layout = encode))
        assertEquals("张三", keyed.lookup("zhangsan").single().name)
    }

    @Test fun latinNamesOnEveryKeyboard() {
        val idx = index("Tom Lee", "McAdams")
        assertEquals("Tom Lee", idx.lookup("tomlee").single().name)
        assertEquals("Tom Lee", idx.keyed(flypy).lookup("tomlee").single().name)
        assertEquals("McAdams", idx.keyed(ContactIndex.Keys(layout = ContactIndex.T9)).lookup("6223267").single().name)
        assertTrue(idx.hasLatinWord("McAdams"))
        assertTrue(idx.hasLatinWord("Lee"))
        assertFalse(idx.hasLatinWord("Adams"))
    }

    @Test fun bracketNotesAreDroppedAndOddNamesSkipped() {
        val idx = index("张三（公司）", "妈", "张3", "Tom Lee")
        assertEquals("张三", idx.lookup("zhangsan").single().name)
        // 一个字的、夹数字的名字不能按拼音找，但仍算联系人（剪贴板照样挡）。
        assertTrue(idx.lookup("ma").isEmpty())
        assertTrue(idx.containsText("妈"))
        assertEquals(4, idx.size)
    }

    @Test fun containsTextMatchesNamesOnly() {
        val idx = index("张三")
        assertTrue(idx.containsText(" 张三 "))
        assertFalse(idx.containsText("张三你好"))
        assertFalse(idx.containsText("13800138000"))
    }

    @Test fun atMostThreePeople() {
        val idx = index("张三", "章三", "张叁", "章叁")
        assertEquals(4, idx.size)
        assertEquals(listOf("张三", "章三", "张叁"), idx.lookup("zhangsan").map { it.name })
        assertEquals(3, idx.keyed(flypy).lookup("vhsj").size)
    }

    @Test fun codesWithHanOrDigitsAreNotLookedUp() {
        assertEquals("zhangsan", ContactIndex.lettersOf("zhang'san"))
        assertEquals("zhangsan", ContactIndex.lettersOf("zhang san"))
        assertNull(ContactIndex.lettersOf("张san"))
        assertNull(ContactIndex.lettersOf("zhang3"))
        val plain = ContactIndex.Keys()
        assertNull(plain.typed("张san"))
        assertEquals("zhangsan", plain.typed("Zhang'San"))
        assertNull(ContactIndex.T9("9426a3"))
    }
}

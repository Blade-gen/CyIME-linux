package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「我的短语」在注音（大千）里打出的键码（注音用户 11-29：注音不支持自定义短语）。 */
class ZhuyinPhraseCodesTest {
    @Test fun bopomofoCodesBecomeDaqianKeys() {
        // ㄉㄓ = 2 5；写了声调的再给一份不带声调的。
        assertEquals(listOf("25"), ZhuyinPhraseCodes.codes("ㄉㄓ"))
        assertEquals(listOf("2u453", "2u5"), ZhuyinPhraseCodes.codes("ㄉㄧˋㄓˇ"))
        // 第一声是空格：码表里空格是分隔，只给不带声调的。
        assertEquals(listOf("vu"), ZhuyinPhraseCodes.codes("ㄒㄧˉ"))
    }

    @Test fun pinyinSyllablesFollowTheSchemaSpelling() {
        // 同 cyime_zhuyin.schema.yaml 的拼写：拼音 → 注音 → 大千键位。
        assertEquals("2u", ZhuyinPhraseCodes.syllableKeys("di"))      // ㄉㄧ
        assertEquals("5", ZhuyinPhraseCodes.syllableKeys("zhi"))      // ㄓ
        assertEquals("cj/", ZhuyinPhraseCodes.syllableKeys("hong"))   // ㄏㄨㄥ
        assertEquals("rm0", ZhuyinPhraseCodes.syllableKeys("juan"))   // ㄐㄩㄢ
        assertEquals("u.", ZhuyinPhraseCodes.syllableKeys("you"))     // ㄧㄡ
        assertEquals("mp", ZhuyinPhraseCodes.syllableKeys("yun"))     // ㄩㄣ
        assertEquals("-", ZhuyinPhraseCodes.syllableKeys("er"))       // ㄦ
        assertEquals("n", ZhuyinPhraseCodes.syllableKeys("si"))       // ㄙ
        assertEquals("xm,", ZhuyinPhraseCodes.syllableKeys("lve"))    // ㄌㄩㄝ
        assertEquals(listOf("2u5"), ZhuyinPhraseCodes.codes("dizhi"))
        assertEquals(listOf("2u5"), ZhuyinPhraseCodes.codes("di'zhi"))
    }

    @Test fun pinyinInitialsAlsoStandForRetroflexes() {
        // 拼音简拼 dz 是 地址：z 既是 ㄗ 也代 ㄓ。
        assertEquals(listOf("2y", "25"), ZhuyinPhraseCodes.codes("dz"))
        assertEquals(listOf("5"), ZhuyinPhraseCodes.codes("zh"))
    }

    @Test fun untypableCodesAreDropped() {
        // 带数字、符号的拼音码在注音里打不出来；注音和字母混写也不收。
        assertTrue(ZhuyinPhraseCodes.codes("dz1").isEmpty())
        assertTrue(ZhuyinPhraseCodes.codes("a@b").isEmpty())
        assertTrue(ZhuyinPhraseCodes.codes("ㄉz").isEmpty())
        assertTrue(ZhuyinPhraseCodes.codes(" ").isEmpty())
    }

    @Test fun onlyTheZhuyinSchemaGetsTheCopy() {
        // 注音的改动只经过这一个挂钩：别的方案拿到 null，短语照旧。
        val zhuyin = ZhuyinPhraseCodes.keyedPhrases("cyime_zhuyin")!!
        assertEquals(ZhuyinPhraseCodes.DICT, zhuyin.dictName)
        assertFalse(zhuyin.digitCodes)
        assertTrue(zhuyin.options.getValue("preedit_format").startsWith("[\"xlit|"))
        // 候选旁的注释也是注音（平板 11-29：地址 旁边显示 25）。
        assertEquals(zhuyin.options.getValue("preedit_format"), zhuyin.options.getValue("comment_format"))
        for (other in listOf("rime_ice", "t9", "pinyin_14jian", "double_pinyin_flypy", "wubi86", "cyime_cangjie", "cyime_quick"))
            assertNull(other, ZhuyinPhraseCodes.keyedPhrases(other))
    }
}

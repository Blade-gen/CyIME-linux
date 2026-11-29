package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InputTextLocaleTest {
    @Test fun hanCharactersFollowTheInputLanguageNotTheSystem() {
        // 11-15: 日文系统上打中文，候选的「直」「骨」是日本写法；Gboard 跟着键盘语言换。
        assertEquals("zh-CN", inputTextLocaleTag(InputLanguage.CHINESE, InputScheme.PINYIN, false))
        assertEquals("zh-CN", inputTextLocaleTag(InputLanguage.CHINESE, InputScheme.WUBI, false))
        assertEquals("繁体输出开着按台湾写法", "zh-TW", inputTextLocaleTag(InputLanguage.CHINESE, InputScheme.PINYIN, true))
        assertEquals("zh-TW", inputTextLocaleTag(InputLanguage.CHINESE, InputScheme.ZHUYIN, false))
        assertEquals("zh-TW", inputTextLocaleTag(InputLanguage.CHINESE, InputScheme.CANGJIE, false))
        assertEquals("ja-JP", inputTextLocaleTag(InputLanguage.JAPANESE, InputScheme.ROMAJI, false))
        assertEquals("ko-KR", inputTextLocaleTag(InputLanguage.KOREAN, InputScheme.DIRECT, false))
        assertNull("字母语言跟系统走", inputTextLocaleTag(InputLanguage.ENGLISH, InputScheme.DIRECT, false))
        assertNull(inputTextLocaleTag(InputLanguage.FRENCH, InputScheme.DIRECT, false))
    }

    private val zhCN = listOf(java.util.Locale.forLanguageTag("zh-CN"))
    private val jaJP = listOf(java.util.Locale.forLanguageTag("ja-JP"))

    @Test fun committedHanTextCarriesTheInputLanguage() {
        // 11-16: 日语键盘打「自信」，上屏后输入框按中文写法画。系统是中文时上屏带上 ja-JP。
        assertTrue(needsTextLocale("自信", "ja-JP", zhCN))
        assertTrue(needsTextLocale("じしん自信", "ja-JP", zhCN))
        assertTrue("扩展 B 区的字也算", needsTextLocale("𠮷", "ja-JP", zhCN))
        // 没有汉字（假名、谚文、字母、标点）不标；不知道写法（字母语言）不标。
        assertFalse(needsTextLocale("じしん", "ja-JP", zhCN))
        assertFalse(needsTextLocale("한국어", "ko-KR", zhCN))
        assertFalse(needsTextLocale("hello,", "zh-CN", jaJP))
        assertFalse(needsTextLocale("自信", null, zhCN))
    }

    @Test fun sameWritingAsTheSystemIsNotMarked() {
        // 11-29: QQ 改群昵称把标记算进字数（两三个字占二三十个字符，#703 两边带尖括号）。和系统写法一样就不标。
        assertFalse("中文系统打简体", needsTextLocale("改个昵称", "zh-CN", zhCN))
        assertFalse("日文系统打日语", needsTextLocale("自信", "ja-JP", jaJP))
        assertFalse("台湾系统打注音", needsTextLocale("暱稱", "zh-TW", listOf(java.util.Locale.forLanguageTag("zh-Hant-TW"))))
        assertFalse("香港系统也是繁体写法", needsTextLocale("暱稱", "zh-TW", listOf(java.util.Locale.forLanguageTag("zh-HK"))))
        assertFalse("没有中日韩语言时按简体画", needsTextLocale("改个昵称", "zh-CN", listOf(java.util.Locale.US)))
        assertFalse("列表里第一个中日韩语言算", needsTextLocale("改个昵称", "zh-CN",
            listOf(java.util.Locale.US, java.util.Locale.forLanguageTag("zh-CN"), java.util.Locale.JAPAN)))
        // 写法不同照旧标。
        assertTrue("日文系统打中文", needsTextLocale("改个昵称", "zh-CN", jaJP))
        assertTrue("中文系统开繁体输出", needsTextLocale("暱稱", "zh-TW", zhCN))
        assertTrue("英文系统+日文排第二时打中文", needsTextLocale("改个昵称", "zh-CN", listOf(java.util.Locale.US, java.util.Locale.JAPAN)))
        assertTrue("中文系统打韩文汉字", needsTextLocale("自信", "ko-KR", zhCN))
    }
}

package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.RimeEngine
import com.kingzcheung.xime.rime.flypySyllable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceSelectionMappingTest {
    private fun session(input: String, text: String, bounds: List<Int>, start: Int, end: Int) =
        SentenceEditSession(1, "double_pinyin_flypy", RimeEngine.SentenceEditSnapshot(input, text, bounds, 1), start, end)

    @Test fun retypingOriginalRestoresTheWordAndSpaceKeyOnlyForTheWholeUnselectedSpan() {
        for (keys in listOf("ren", "EEB", "rf")) {
            val selected = session("a" + keys + "b", "前人后", listOf(0, 1, 1 + keys.length, 2 + keys.length), 1, 2)
            assertNull(selected.retypedOriginal(keys.dropLast(1), false, false))
            assertEquals(RimeEngine.SentenceEditCandidate("人", keys), selected.retypedOriginal(keys, false, false))
            assertNull("已确认一部分不能重置", selected.retypedOriginal(keys, true, false))
            assertNull("手选读音优先", selected.retypedOriginal(keys, false, true))
        }
    }

    @Test fun mapsSelectionToRawAndFullPinyinWithoutChangingText() {
        val selected = session("nihk", "你好", listOf(0, 2, 4), 1, 2)
        assertEquals("hk", "nihk".substring(selected.displaySelection("nihk")!!))
        assertEquals("hk", "ni'hk".substring(selected.displaySelection("ni'hk")!!))
        assertEquals("hao", "ni'hao".substring(selected.displaySelection("ni'hao")!!))
    }

    @Test fun mapsSingleLetterCodeAndRejectsUnrelatedDisplay() {
        val selected = session("hnk", "好你", listOf(0, 1, 3), 0, 1)
        assertEquals("h", "h'nk".substring(selected.displaySelection("h'nk")!!))
        assertNull(selected.displaySelection("different"))
    }
    @Test fun originalReadingsFollowTheRemainingUnchangedCode() {
        val selected = session("nihkhv", "你好回", listOf(0, 2, 4, 6), 0, 3)
        assertEquals(0, selected.originalRemainingStart("nihkhv", ""))
        assertEquals(1, selected.originalRemainingStart("hkhv", "ni"))
        assertEquals(2, selected.originalRemainingStart("hv", "nihk"))
        assertNull(selected.originalRemainingStart("hkhv", "xx"))
        assertNull(selected.originalRemainingStart("zz", "ni"))
    }

    @Test fun t9DraftKeepsBothSidesAndTheOriginalDigits() {
        val sentence = "中华人民共和国"
        val keys = "94664482736646466443486"
        val snapshot = RimeEngine.SentenceEditSnapshot(keys, sentence, listOf(0, 5, 8, 11, 14, 18, 20, 23), 5)
        val draft = SentenceEditSession(7, "t9_pinyin", snapshot, 2, 3, t9SameReading = true)
        assertEquals("736", draft.originalCode)
        assertEquals("人", draft.originalWord)
        val shown = "zhong hua ren min gong he guo"
        assertEquals("ren", shown.substring(draft.displaySelection(shown)!!))
        assertEquals("中华仁民共和国", draft.sentence("仁"))
        assertEquals(sentence, draft.sentence(draft.originalWord))
        assertEquals(2, draft.originalRemainingStart("736", ""))
        assertNull(draft.originalRemainingStart("73", ""))
        assertEquals(keys, snapshot.input)
    }

    @Test fun originalCodeMatchingIgnoresSeparators() {
        val selected = session("ni'hk'hv", "你好回", listOf(0, 3, 6, 8), 0, 3)
        assertEquals(1, selected.originalRemainingStart("hkhv", "ni"))
        assertEquals(2, selected.originalRemainingStart("hv", "ni'hk"))
    }

    @Test fun reselectingWhileEditingMapsTheShownSentenceBackToTheOriginal() {
        // 我们明天下午去开会：正在改「明天」(2..4)，首选显示「我们明日下午去开会」（替换也是两个字）。
        val bounds = (0..9).map { it * 2 }
        val editing = session("x".repeat(18), "我们明天下午去开会", bounds, 2, 4)
        assertEquals(4 to 6, editing.reselectRange(4, 6, 2))
        assertEquals(0 to 2, editing.reselectRange(0, 2, 2))
        // 拖进正在改的这段：端点算整段原来的字。
        assertEquals(2 to 6, editing.reselectRange(3, 6, 2))
        // 替换变成三个字：后面的位置往回挪一格。
        assertEquals(4 to 6, editing.reselectRange(5, 7, 3))
        // 替换删空了：后半直接接在前半后面。
        assertEquals(4 to 6, editing.reselectRange(2, 4, 0))
        assertEquals(1 to 2, editing.reselectRange(1, 2, 0))
        assertNull(editing.reselectRange(5, 5, 2))
        assertNull(editing.reselectRange(8, 12, 2))
    }

    @Test fun mergedKeyCodeShowsTheOriginalReadingWhileUnchanged() {
        // 14 键：我们明天 = wo men ming tian，内部码 UQ mEB mUBG TUAB（明天 12-06 平板显示成 mUBGTUAB）。
        val input = "UQmEBmUBGTUAB"
        val snapshot = RimeEngine.SentenceEditSnapshot(input, "我们明天", listOf(0, 2, 5, 9, 13), 1,
            listOf("wo", "men", "ming", "tian"))
        val editing = SentenceEditSession(1, "pinyin_14jian", snapshot, 2, 4)
        assertEquals("ming'tian", editing.shownCode("mUBGTUAB", ""))
        // 选了「明」以后剩下的还是原来的「天」。
        assertEquals("tian", editing.shownCode("TUAB", "mUBG"))
        // 自己新打的编码照旧。
        assertEquals("TUQ", editing.shownCode("TUQ", ""))
        // 读音字母数对不上键数（简拼等）时不换。
        val short = SentenceEditSession(1, "pinyin_14jian", snapshot.copy(readings = listOf("wo", "men", "ming", "ti")), 2, 4)
        assertEquals("mUBGTUAB", short.shownCode("mUBGTUAB", ""))
        // 没有读音（26 键小写编码）照旧。
        assertEquals("mingtian", session("womenmingtian", "我们明天", listOf(0, 2, 5, 9, 13), 2, 4).shownCode("mingtian", ""))
    }
    @Test fun customMergedLayoutShowsReadingsNotRepresentativeLetters() {
        // 自建十八键（we rt io sd fg jk xc bn 合并，点按送第一个字母）全拼：我们明天 = wi mwb mibf riab。
        val pinyin = RimeEngine.SentenceEditSnapshot("wimwbmibfriab", "我们明天", listOf(0, 2, 5, 9, 13), 1,
            listOf("wo", "men", "ming", "tian"))
        val editing = SentenceEditSession(1, "custom_pinyin_18", pinyin, 2, 4)
        assertEquals("ming'tian", editing.shownCode("mibfriab", "", mergedKeys = true))
        // 小写代表字母自己看不出是合并键：不说就照原样（26 键）。
        assertEquals("mibfriab", editing.shownCode("mibfriab", ""))
        // 同一个键盘上的小鹤双拼：wo mf mk tm 打成 wi mf mj rm；编码泡显示双拼键，开着显示全拼时显示全拼。
        val flypy = RimeEngine.SentenceEditSnapshot("wimfmjrm", "我们明天", listOf(0, 2, 4, 6, 8), 1,
            listOf("wo", "men", "ming", "tian"))
        val double = SentenceEditSession(1, "double_pinyin_flypy_custom_pinyin_18", flypy, 2, 4)
        assertEquals("mk'tm", double.shownCode("mjrm", "", mergedKeys = true, keysOf = { flypySyllable(it) }))
        assertEquals("ming'tian", double.shownCode("mjrm", "", mergedKeys = true, keysOf = { flypySyllable(it) }, fullPinyin = true))
        assertEquals("tm", double.shownCode("rm", "mj", mergedKeys = true, keysOf = { flypySyllable(it) }))
        // 双拼简拼（一个字一个键）对不上键数，照原样。
        val abbreviated = SentenceEditSession(1, "double_pinyin_flypy_custom_pinyin_18",
            flypy.copy(input = "wimfmr", boundaries = listOf(0, 2, 4, 5, 6)), 2, 4)
        assertEquals("mr", abbreviated.shownCode("mr", "", mergedKeys = true, keysOf = { flypySyllable(it) }))
    }
}

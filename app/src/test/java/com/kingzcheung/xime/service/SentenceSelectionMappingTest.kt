package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.RimeEngine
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
}

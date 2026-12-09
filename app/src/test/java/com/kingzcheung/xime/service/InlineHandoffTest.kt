package com.kingzcheung.xime.service

import org.junit.Assert.*
import org.junit.Test

/** 12-07 红米 K70 Pro 桌面「添加小部件」搜索框：第一个键的编码被宿主带进新框后接着打。 */
class InlineHandoffTest {
    private val pkg = "com.miui.home"
    private val schema = "double_pinyin_flypy"
    private fun handoff(code: String = "k", keys: String = "k", at: Long = 1000L) = InlineHandoff(pkg, code, keys, schema, at)

    @Test fun firstKeyCarriedIntoNewFieldIsAdopted() {
        assertEquals(DetachedComposition(0, 1), inlineHandoffRegion(handoff(), pkg, schema, 1200L, 1, 1, "k", ""))
    }

    @Test fun codeAfterExistingTextIsAdoptedAtItsEnd() {
        val h = handoff(code = "kuai'di", keys = "kd")
        assertEquals(DetachedComposition(3, 10), inlineHandoffRegion(h, pkg, schema, 1100L, 10, 10, "快kuai'di", ""))
    }

    @Test fun otherAppLateOrMovedSchemaIsNotAdopted() {
        assertNull(inlineHandoffRegion(handoff(), "com.other", schema, 1200L, 1, 1, "k", ""))
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 1000L + INLINE_HANDOFF_WINDOW_MS + 1, 1, 1, "k", ""))
        assertNull(inlineHandoffRegion(handoff(), pkg, "luna_pinyin", 1200L, 1, 1, "k", ""))
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 999L, 1, 1, "k", ""))
    }

    @Test fun fieldWithoutTheCodeIsLeftAlone() {
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 1200L, 0, 0, "", ""))
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 1200L, 1, 1, "x", ""))
        // 光标后还有字、有选区、读不到文字：不接。
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 1200L, 1, 1, "k", "a"))
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 1200L, 0, 1, "", "k"))
        assertNull(inlineHandoffRegion(handoff(), pkg, schema, 1200L, 1, 1, null, ""))
        assertNull(inlineHandoffRegion(null, pkg, schema, 1200L, 1, 1, "k", ""))
    }

    @Test fun onlyLetterKeysAreReplayed() {
        assertEquals("kd", inlineHandoffKeys("kd", "kuai'di"))
        assertEquals("xian'", inlineHandoffKeys("xian'", "xian'"))
        assertNull(inlineHandoffKeys("", "k"))
        assertNull(inlineHandoffKeys("23", "ad"))
        assertNull(inlineHandoffKeys("kd", "快di"))
        assertNull(inlineHandoffKeys("Kd", "Kuai'di"))
    }

    @Test fun adoptedTrackerContinuesFromRegion() {
        val t = InlineCompositionTracker()
        t.adopted("k", 0)
        assertTrue(t.active)
        assertEquals("k", t.text)
        assertEquals(1, t.caret)
        assertEquals(0, t.start)
        assertEquals(-1, t.reportedStart)
        // 宿主随后报来组合区：照常记起点。
        t.selectionReported(1, 1, 0, 1)
        assertEquals(0, t.reportedStart)
    }
}

package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SemicolonShiftKeyTest {
    @Test
    fun shiftBecomesIngOnlyWhileAFinalIsAwaited() {
        // 空闲、打完一个音节时 Shift 照旧；打了声母（或零声母的 o）等韵母时是 ing。
        assertFalse(awaitsDoublePinyinFinal(""))
        assertTrue(awaitsDoublePinyinFinal("b"))
        assertTrue(awaitsDoublePinyinFinal("o"))
        assertFalse(awaitsDoublePinyinFinal("b;"))
        assertTrue(awaitsDoublePinyinFinal("b;g"))
        assertFalse(awaitsDoublePinyinFinal("b;gr"))
        // 手动分隔符不算键。
        assertTrue(awaitsDoublePinyinFinal("b;'g"))
        assertFalse(awaitsDoublePinyinFinal("b;'gr"))
    }

    /**
     * 12-08/12-09 统一辅助码候选栏入口（方案 B）：
     * - 不再占用 Shift 键或九键「符」键，统一在候选栏右侧进入；
     * - 仅开「双拼直接辅助」且未开「笔画与声调辅助」时隐藏「辅」键，省出候选宽度；
     * - 开启笔画与声调、间接辅助、全拼/九键或已打开补码时显示「辅」键。
     */
    @Test
    fun auxChipShowsOnCandidateBarAcrossSupportedLayoutsWhileComposing() {
        assertFalse(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = false, inputText = "", auxCodeOpen = false))
        assertTrue(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "hc", auxCodeOpen = false))
        assertTrue(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "74", auxCodeOpen = false))
        assertTrue(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = false, inputText = "", auxCodeOpen = true))
        assertFalse(auxCodeChipShown(auxEnabled = false, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "hc", auxCodeOpen = false))
        assertFalse(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = true,
            isComposing = true, inputText = "hc", auxCodeOpen = false))
        // 纯双拼直接辅助（未开笔画声调且当前方案布局支持直接辅助）→ 隐藏「辅」键。
        assertFalse(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "hc", auxCodeOpen = false,
            strokeToneEnabled = false, directAuxActive = true))
        // 同配置下切到全拼或九键（directAuxActive = false）→ 照常显示「辅」键。
        assertTrue(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "hao", auxCodeOpen = false,
            strokeToneEnabled = false, directAuxActive = false))
        // 开了笔画与声调辅助时，即使同时开直接辅助也要显示「辅」键。
        assertTrue(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "hc", auxCodeOpen = false,
            strokeToneEnabled = true, directAuxActive = true))
        // 已经打开补码时必须显示「辅」键，方便收起。
        assertTrue(auxCodeChipShown(auxEnabled = true, layoutSupports = true, isAsciiMode = false,
            isComposing = true, inputText = "hc", auxCodeOpen = true,
            strokeToneEnabled = false, directAuxActive = true))
    }
}

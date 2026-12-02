package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 开着翻译栏（12-02 他报「打开翻译栏 界面错位」）：候选栏不跟着放大，拼音气泡、小签、编辑条摆到翻译栏上面。 */
class TranslateBarLayoutTest {
    @Test
    fun `开翻译栏前后候选栏放大倍数一样`() {
        // 平板九键：卡片宽 1493dp；不开栏时卡片（去掉底部留白）高 440dp，开栏后多 48dp。
        val closed = candidateBarScale(1493f, candidateBarScalePanelHeightDp(440f + 16f, 16, 0))
        val open = candidateBarScale(1493f, candidateBarScalePanelHeightDp(440f + 16f + TOOL_PANEL_BAR_HEIGHT, 16,
            toolPanelExtraHeight(visible = true, display = "LIVE")))
        assertEquals(closed, open, 0f)
        // AI 工具面板（170dp）同理。
        val panel = candidateBarScale(1493f, candidateBarScalePanelHeightDp(440f + 16f + TOOL_PANEL_HEIGHT, 16,
            toolPanelExtraHeight(visible = true, display = "DIRECT")))
        assertEquals(closed, panel, 0f)
    }

    @Test
    fun `拼音浮层让出的高度和窗口加高同一口径`() {
        assertEquals(0, preeditPopupLiftDp(false, null, false, false, 0, false))
        assertEquals(TOOL_PANEL_BAR_HEIGHT, preeditPopupLiftDp(true, "LIVE", false, false, 0, false))
        assertEquals(TOOL_PANEL_HEIGHT, preeditPopupLiftDp(true, "DIRECT", false, false, 0, false))
        assertEquals(TOOL_PANEL_COMPACT_HEIGHT, preeditPopupLiftDp(true, "DIRECT", true, false, 0, false))
        // 全屏展示面板不在候选栏上面，不让。
        assertEquals(0, preeditPopupLiftDp(true, "PASSIVE", false, false, 0, false))
        // 剪贴板搜索：结果区加搜索框。
        assertEquals(200 + CLIPBOARD_SEARCH_PANEL_HEIGHT, preeditPopupLiftDp(false, null, false, true, 200, false))
        assertEquals(TOOL_PANEL_BAR_HEIGHT + 200 + CLIPBOARD_SEARCH_INLINE_PANEL_HEIGHT,
            preeditPopupLiftDp(true, "LIVE", false, true, 200, true))
    }
}

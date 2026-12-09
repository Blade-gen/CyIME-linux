package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12-07 视频：调节界面中缝的两条竖线要落在两半按键的内侧边上，折叠屏内屏两半居中时也一样。 */
class SplitResizeEdgesTest {
    @Test
    fun withoutFoldTheGapIsCentred() {
        val (left, right) = splitInnerEdgesEstimate(widthDp = 1000f, gapFraction = 0.2f, gutterDp = 8f, panels = null)
        assertEquals(400f, left, 0.001f)
        assertEquals(600f, right, 0.001f)
    }

    @Test
    fun onAFoldEachHalfIsCentredOnItsPanel() {
        val width = 840f
        val gutter = 8f
        val panels = 420f to 420f
        val gap = FoldKeyboardGeometry.defaultGap(width, gutter, panels)
        val half = FoldKeyboardGeometry.halfWidth(width, gap, gutter)
        val (left, right) = splitInnerEdgesEstimate(width, gap, gutter, panels)
        // 每半（含两边留边）的中心正好是那块屏的中心。
        assertEquals(panels.first / 2f, left - half / 2f, 0.01f)
        assertEquals(width - panels.second / 2f, right + half / 2f, 0.01f)
        // 竖线比按平常居中估算的往里挪（视频里画在按键里的那段）。
        val plain = splitInnerEdgesEstimate(width, gap, gutter, panels = null)
        assertTrue(left > plain.first && right < plain.second)
    }

    @Test
    fun matchesTheKeyboardLayoutGapAfterSides() {
        val width = 900f
        val gutter = 8f
        val panels = 430f to 470f
        val gap = 0.4f
        val half = FoldKeyboardGeometry.halfWidth(width, gap, gutter)
        val sides = FoldKeyboardGeometry.centeredSides(panels, half, gutter)!!
        val inner = width - sides.first - sides.second
        val gapPx = FoldKeyboardGeometry.gapAfterSides(width, gap, gutter, sides) * inner
        val (left, right) = splitInnerEdgesEstimate(width, gap, gutter, panels)
        assertEquals(gapPx, right - left, 0.01f)
        assertEquals(sides.first + gutter + half, left, 0.01f)
    }
}

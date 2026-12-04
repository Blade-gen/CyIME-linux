package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 折叠屏：分体两半居中在折痕两边、半折时键盘铺满下半屏（12-04）。尺寸都是 dp。 */
class FoldKeyboardGeometryTest {
    private val gutter = 8f

    /** 书本式内屏竖拿：768 宽，折痕在正中（三星报的折痕宽 0）。 */
    private val bookInner = KeyboardFold(384f, 0f, 384f, 860f, 768f, 860f, vertical = true, halfOpened = false)

    @Test fun splitHalvesAreCentredOnEachSideOfTheFold() {
        val panels = FoldKeyboardGeometry.splitPanels(bookInner, 0f, 768f)!!
        assertEquals(384f to 384f, panels)
        val gap = FoldKeyboardGeometry.defaultGap(768f, gutter, panels)
        val half = FoldKeyboardGeometry.halfWidth(768f, gap, gutter)
        // 每半占那块屏的 72%（三星截图 683/960）。
        assertEquals(384f * FoldKeyboardGeometry.DEFAULT_HALF_PANEL_FRACTION, half, 0.01f)
        val sides = FoldKeyboardGeometry.centeredSides(panels, half, gutter)!!
        assertEquals(sides.first, sides.second, 0.01f)
        // 左半中心 = 左块屏中心，右半中心 = 右块屏中心。
        val leftCentre = sides.first + gutter + half / 2f
        val rightCentre = 768f - sides.second - gutter - half / 2f
        assertEquals(192f, leftCentre, 0.01f)
        assertEquals(576f, rightCentre, 0.01f)
        // 留白以后键不变小：变窄的键盘区里每半还是这么宽，中缝盖住折痕。
        val after = FoldKeyboardGeometry.gapAfterSides(768f, gap, gutter, sides)
        val inner = 768f - sides.first - sides.second
        assertEquals(half, FoldKeyboardGeometry.halfWidth(inner, after, gutter), 0.01f)
        val gapLeft = sides.first + gutter + half
        assertEquals(true, gapLeft < 384f && 768f - gapLeft > 384f)
    }

    @Test fun aHingeWithWidthSplitsTheRemainingPanels() {
        val hinge = bookInner.copy(left = 374f, right = 394f)
        assertEquals(374f to 374f, FoldKeyboardGeometry.splitPanels(hinge, 0f, 768f))
    }

    @Test fun userGapKeepsItsKeySizeAndOnlyMovesTheHalves() {
        val panels = 384f to 384f
        val saved = 0.12f
        val half = FoldKeyboardGeometry.halfWidth(768f, saved, gutter)
        val sides = FoldKeyboardGeometry.centeredSides(panels, half, gutter)!!
        val after = FoldKeyboardGeometry.gapAfterSides(768f, saved, gutter, sides)
        assertEquals(half, FoldKeyboardGeometry.halfWidth(768f - sides.first - sides.second, after, gutter), 0.01f)
    }

    @Test fun halvesWiderThanTheirPanelStayAtTheEdges() {
        assertNull(FoldKeyboardGeometry.centeredSides(384f to 384f, 380f, gutter))
    }

    @Test fun noCentringWithoutAVerticalFoldAcrossAFullWidthKeyboard() {
        assertNull(FoldKeyboardGeometry.splitPanels(null, 0f, 768f))
        // 悬浮或窄窗口：键盘没铺满窗口。
        assertNull(FoldKeyboardGeometry.splitPanels(bookInner, 134f, 634f))
        // 折痕偏到一边（副屏、三折叠只开一块）。
        assertNull(FoldKeyboardGeometry.splitPanels(bookInner.copy(left = 100f, right = 100f), 0f, 768f))
        // 横折痕（翻盖机）不分左右。
        assertNull(FoldKeyboardGeometry.splitPanels(bookInner.copy(vertical = false), 0f, 768f))
    }

    /** 翻盖机内屏 412×915，折痕在 457，半折立在桌上：键盘从折痕铺到底，导航条 48 另算。 */
    @Test fun t9FoldHalvesAreTheSameSizeAndCentredInTheirPanels() {
        // 九键拆成数字、字母两半：两半一样大，按较窄那块屏的 72%，各自居中。
        val even = T9SplitPlacement.fold(768f, 384f to 384f)
        assertEquals(384f * 0.72f, even.half, 0.01f)
        assertEquals(192f, even.leftX + even.half / 2f, 0.01f)
        assertEquals(576f, even.rightX + even.half / 2f, 0.01f)
        assertEquals(384f, even.middle, 0.01f)
        val hinge = T9SplitPlacement.fold(768f, 374f to 374f)
        assertEquals(374f * 0.72f, hinge.half, 0.01f)
        assertEquals(768f - 187f, hinge.rightX + hinge.half / 2f, 0.01f)
    }

    @Test fun t9SplitOnWideScreensSticksToTheGuttersLikeTheLetterSplit() {
        // 平板横屏 1280dp、缝 12%：两半贴左右留边，中缝在正中。
        val p = T9SplitPlacement.edges(1280f, 8f, 0.12f)
        assertEquals((1280f - 16f - 0.12f * 1280f) / 2f, p.half, 0.01f)
        assertEquals(8f, p.leftX, 0.01f)
        assertEquals(1280f - 8f, p.rightX + p.half, 0.01f)
        assertEquals(0.12f * 1280f, p.rightX - (p.leftX + p.half), 0.01f)
        assertEquals(640f, p.middle, 0.01f)
    }

    @Test fun tabletopFillsTheLowerHalf() {
        val flip = KeyboardFold(0f, 457f, 412f, 457f, 412f, 915f, vertical = false, halfOpened = true)
        assertEquals(410, FoldKeyboardGeometry.tabletopKeyboardHeight(flip, 48f))
        assertNull(FoldKeyboardGeometry.tabletopKeyboardHeight(flip.copy(halfOpened = false), 48f))
        assertNull(FoldKeyboardGeometry.tabletopKeyboardHeight(flip.copy(vertical = true), 48f))
        assertNull(FoldKeyboardGeometry.tabletopKeyboardHeight(null, 48f))
        // 折痕不在中间附近不算。
        assertNull(FoldKeyboardGeometry.tabletopKeyboardHeight(flip.copy(top = 120f, bottom = 120f), 48f))
        assertNotNull(FoldKeyboardGeometry.tabletopKeyboardHeight(flip.copy(top = 440f, bottom = 470f), 0f))
    }
}

package com.kingzcheung.xime.ui.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分体外侧边（12-07 群友：更新 1.16.8 后宽屏横屏两边留白怎么调都去不掉）：
 * 没拖过时平常贴边、折叠屏照 12-04 居中在折痕两边；拖过外侧边就按拖的对称留白，0 就是贴边。尺寸都是 dp。
 */
class SplitOuterEdgeTest {
    private val gutter = 8f

    @After fun clearFold() { KeyboardFoldState.fold = null }

    @Test fun withoutOuterSettingTabletsStickToTheEdgesLike115() {
        val p = SplitPlacement.resolve(1280f, 0.2f, gutter, panels = null, outerDp = null)
        assertFalse(p.hasSides)
        assertEquals(0.2f, p.gapFraction, 1e-6f)
        assertEquals(0f to 1280f, p.outerEdges(1280f))
        // 两半贴左右 8dp 留边，内侧边离中线各半个缝。
        val (left, right) = p.innerEdges(1280f, gutter)
        assertEquals(640f - 0.1f * 1280f, left, 0.01f)
        assertEquals(640f + 0.1f * 1280f, right, 0.01f)
    }

    @Test fun withoutOuterSettingFoldablesKeepTheDecember4Centring() {
        // 书本式内屏 768 宽、折痕在正中，自动缝宽：和 12-04 的 FoldKeyboardGeometry 结果一模一样。
        val panels = 384f to 384f
        val gap = FoldKeyboardGeometry.defaultGap(768f, gutter, panels)
        val p = SplitPlacement.resolve(768f, gap, gutter, panels, outerDp = null)
        val half = FoldKeyboardGeometry.halfWidth(768f, gap, gutter)
        val sides = FoldKeyboardGeometry.centeredSides(panels, half, gutter)!!
        assertTrue(p.foldCentered)
        assertEquals(sides, p.sides)
        assertEquals(FoldKeyboardGeometry.gapAfterSides(768f, gap, gutter, sides), p.gapFraction, 1e-6f)
        assertEquals(splitInnerEdgesOld(768f, gap, panels), p.innerEdges(768f, gutter))
    }

    @Test fun outerZeroSticksToTheEdgesEvenOnAFoldable() {
        // 群友要的：调到 0 就贴边。折叠屏也一样，只是不再居中。
        val p = SplitPlacement.resolve(1100f, 0.25f, gutter, 550f to 550f, outerDp = 0f)
        assertFalse(p.hasSides)
        assertFalse(p.foldCentered)
        assertEquals(0.25f, p.gapFraction, 1e-6f)
        assertEquals(0f to 1100f, p.outerEdges(1100f))
    }

    @Test fun draggingTheOuterEdgeOnlyNarrowsTheHalves() {
        val width = 1280f
        val none = SplitPlacement.resolve(width, 0.2f, gutter, null, 0f)
        val some = SplitPlacement.resolve(width, 0.2f, gutter, null, 60f)
        assertEquals(60f to 60f, some.sides)
        assertEquals(60f to width - 60f, some.outerEdges(width))
        // 中缝的 dp 宽和内侧边都不动。
        assertEquals(0.2f * width, some.gapFraction * some.areaWidth(width), 0.01f)
        assertEquals(none.innerEdges(width, gutter).first, some.innerEdges(width, gutter).first, 0.01f)
        assertEquals(none.innerEdges(width, gutter).second, some.innerEdges(width, gutter).second, 0.01f)
    }

    @Test fun outerStopsWhereEachHalfStillHasFiveKeys() {
        val max = SplitPlacement.maxOuterDp(800f, 0.2f, gutter)
        val p = SplitPlacement.resolve(800f, 0.2f, gutter, null, 10_000f)
        assertEquals(max, p.sides.first, 0.01f)
        val half = (p.areaWidth(800f) - 2f * gutter - p.gapFraction * p.areaWidth(800f)) / 2f
        assertEquals(5f * SplitKeyboardGeometry.MIN_UNIT_DP, half, 0.01f)
        assertEquals(0f, SplitPlacement.maxOuterDp(300f, 0.5f, gutter), 0.01f)
    }

    @Test fun firstDragOnAFoldableStartsWhereTheKeysAreNow() {
        // 折叠屏自动居中 → 手动：起点就是现在的留白，换算后的缝宽让中缝和两半都不跳。
        val panels = 384f to 384f
        val gap = FoldKeyboardGeometry.defaultGap(768f, gutter, panels)
        val auto = SplitPlacement.resolve(768f, gap, gutter, panels, null)
        val drag = splitOuterDragStart(768f, gap, gutter, outerDp = null, panels = panels)
        assertEquals(auto.sides.first, drag.startDp, 0.01f)
        assertEquals(auto.sides.first, drag.foldDp!!, 0.01f)
        val manual = SplitPlacement.resolve(768f, drag.gapFraction!!, gutter, panels, drag.startDp)
        assertEquals(auto.outerEdges(768f).first, manual.outerEdges(768f).first, 0.01f)
        assertEquals(auto.innerEdges(768f, gutter).first, manual.innerEdges(768f, gutter).first, 0.01f)
        assertEquals(auto.innerEdges(768f, gutter).second, manual.innerEdges(768f, gutter).second, 0.01f)
        // 拖到底就是贴边，吸到 0；往回拖能吸回折叠屏居中的位置。
        assertEquals(0f to "split-outer-edge", drag.after(-drag.startDp - 5f, 8f))
        assertEquals(drag.foldDp to "split-outer-fold", drag.after(3f, 8f))
        assertEquals(drag.maxDp, drag.after(10_000f, 8f).first, 0.01f)
    }

    @Test fun tabletDragStartsAtTheEdgeAndNeedsNoGapChange() {
        val drag = splitOuterDragStart(1280f, 0.2f, gutter, outerDp = null, panels = null)
        assertEquals(0f, drag.startDp, 0.01f)
        assertNull(drag.foldDp)
        assertNull(drag.gapFraction)
        assertEquals(40f to null, drag.after(40f, 8f))
        val saved = splitOuterDragStart(1280f, 0.2f, gutter, outerDp = 40f, panels = null)
        assertEquals(40f, saved.startDp, 0.01f)
    }

    @Test fun t9SplitUsesTheSameOuterEdge() {
        val plain = T9SplitPlacement.edges(1280f, gutter, 0.12f)
        val p = T9SplitPlacement.edges(1280f, gutter, 0.12f, outer = 50f)
        assertEquals(50f + gutter, p.leftX, 0.01f)
        assertEquals(1280f - 50f - gutter, p.rightX + p.half, 0.01f)
        // 中缝不变。
        assertEquals(plain.rightX - (plain.leftX + plain.half), p.rightX - (p.leftX + p.half), 0.01f)
        assertEquals(640f, p.middle, 0.01f)
    }

    @Test fun innerEdgeDragFollowsTheFingerOnceTheOuterEdgeIsSet() {
        KeyboardFoldState.fold = KeyboardFold(384f, 0f, 384f, 860f, 768f, 860f, vertical = true, halfOpened = false)
        assertEquals(4f, SplitKeyboardGeometry.gapDragFactor(768f), 0f)
        assertEquals(2f, SplitKeyboardGeometry.gapDragFactor(768f, outerDp = 30f), 0f)
        KeyboardFoldState.fold = null
        assertEquals(2f, SplitKeyboardGeometry.gapDragFactor(1280f), 0f)
    }

    @Test fun outerSettingPreviewOverridesSavedAndNegativeMeansAuto() {
        assertEquals(12f, splitOuterSetting(null, 12f))
        assertEquals(0f, splitOuterSetting(0f, 12f))
        assertNull(splitOuterSetting(-1f, 12f))
        assertNull(splitOuterSetting(null, null))
    }

    /** 12-07 之前调节框估算内侧边的算法（只认折叠屏居中），用来确认折叠屏没有变。 */
    private fun splitInnerEdgesOld(widthDp: Float, gapFraction: Float, panels: Pair<Float, Float>?): Pair<Float, Float> {
        val half = FoldKeyboardGeometry.halfWidth(widthDp, gapFraction, gutter)
        val sides = panels?.let { FoldKeyboardGeometry.centeredSides(it, half, gutter) } ?: (0f to 0f)
        return (sides.first + gutter + half) to (widthDp - sides.second - gutter - half)
    }
}

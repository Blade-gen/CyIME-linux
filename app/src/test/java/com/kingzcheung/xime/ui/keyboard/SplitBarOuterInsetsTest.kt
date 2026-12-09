package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 分体外侧留白时候选栏／工具栏整行让开两边（12-08 平板截图：外侧边调过后最左的菜单键落在留白上）。 */
class SplitBarOuterInsetsTest {
    @Test
    fun noOuterLeavesBarFullWidth() {
        assertEquals(0f to 0f, splitBarOuterInsets(null, 0f, 2560f))
        // 栏还没量到位置时不让。
        assertEquals(0f to 0f, splitBarOuterInsets(200f to 2360f, Float.NaN, 2560f))
        assertEquals(0f to 0f, splitBarOuterInsets(200f to 2360f, 0f, 0f))
    }

    @Test
    fun barInsetsMatchHalvesOuterEdges() {
        // 平板横屏 2560px，两半外侧各留 200px：整行左右各让 200px。
        assertEquals(200f to 200f, splitBarOuterInsets(200f to 2360f, 0f, 2560f))
        // 栏不从窗口 0 开始（悬浮、两侧有系统让开）：按栏自己的位置算。
        assertEquals(150f to 150f, splitBarOuterInsets(250f to 2310f, 100f, 2360f))
    }

    @Test
    fun insetsNeverGoNegativeOrPastMiddle() {
        // 外侧边在栏外面（键盘区比栏宽）：不让。
        assertEquals(0f to 0f, splitBarOuterInsets(-10f to 2570f, 0f, 2560f))
        // 量歪了也不会让到中线以外。
        assertEquals(1280f to 1280f, splitBarOuterInsets(3000f to -100f, 0f, 2560f))
    }

    @Test
    fun t9OuterEdgesFollowUserOuterAndFold() {
        val gutter = 8f
        // 平板贴边、没拖外侧边：两半贴着键盘边，不用让。
        assertNull(T9SplitPlacement.edges(1280f, gutter, 0.12f).outerEdges(1280f, gutter))
        // 拖过外侧边 50dp：两边各让 50dp。
        val (left, right) = T9SplitPlacement.edges(1280f, gutter, 0.12f, outer = 50f).outerEdges(1280f, gutter)!!
        assertEquals(50f, left, 0.01f)
        assertEquals(1230f, right, 0.01f)
        // 折叠屏居中：让到两半外侧边。
        val fold = T9SplitPlacement.fold(768f, 384f to 384f)
        val (fl, fr) = fold.outerEdges(768f, 0f)!!
        assertEquals(fold.leftX, fl, 0.01f)
        assertEquals(fold.rightX + fold.half, fr, 0.01f)
    }
}

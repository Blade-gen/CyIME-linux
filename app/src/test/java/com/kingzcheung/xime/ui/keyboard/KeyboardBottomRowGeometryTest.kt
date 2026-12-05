package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 键盘下方那排按钮只在竖屏、固定键盘、屏幕够高时出（用户 12-01「如果高度足够的话」）。 */
class KeyboardBottomRowGeometryTest {
    private fun row(width: Int, height: Int, keyboard: Int, hasButtons: Boolean = true, available: Boolean = true) =
        bottomButtonRowDp(hasButtons, available, width, height, keyboard)

    @Test fun tallPhonePortraitGetsTheRow() {
        // 手机竖屏 412×868dp：键盘 300 + 导航条 48 + 这一排 44 = 392，不到 55%（477）
        assertEquals(BOTTOM_BUTTON_ROW_DP, row(412, 868, 300 + 48))
        // 平板竖屏 800×1232dp
        assertEquals(BOTTOM_BUTTON_ROW_DP, row(800, 1232, 420 + 48))
    }

    @Test fun landscapeSplitScreenOrTooTallKeyboardHasNoRow() {
        assertEquals(0, row(868, 412, 220 + 48))
        // 分屏后只剩半屏高
        assertEquals(0, row(412, 430, 300 + 48))
        // 键盘调得很高：加上这一排超过 55%
        assertEquals(0, row(412, 868, 400 + 48))
    }

    @Test fun sharedFooterOnlyAddsMissingHeightAndNeverUsesTheNavigationInset() {
        // 800dp 屏幕最多占 440dp。396 已含导航栏，恰好还能放 44dp。
        for (padding in listOf(0, 1, 28, 44)) {
            val row = bottomButtonRowDp(true, true, 360, 800, 396 + padding, padding)
            assertEquals(44, row)
            assertEquals(440, 396 + padding + (row - padding).coerceAtLeast(0))
        }
        assertEquals(64, bottomButtonRowDp(true, true, 360, 800, 440, 64))
        assertEquals(0, bottomButtonRowDp(true, true, 360, 800, 441, 64))
        assertEquals(0, bottomButtonRowDp(true, true, 360, 800, 397, 0))
    }

    @Test fun cursorHintStaysCenteredOrDisappears() {
        fun button(x: Float) = Rect(x - 24f, 0f, x + 24f, 40f)
        // 底栏从窗口横坐标 20 开始；按实际按钮位置判断，和排列方向无关。
        fun hint(vararg centers: Float) = bottomLiftHintCenter(360f, 34f, 20f, centers.map { button(it + 20) })
        assertEquals(180f, hint(225f, 45f))
        assertNull(hint(180f))
        assertNull(hint(42f, 108f, 180f, 246f))
        assertNull(hint(60f, 180f, 300f))
        assertNull(hint(141f, 300f))
        assertEquals(180f, hint(139f, 221f))
        assertNull(hint(24f, 72f, 120f, 168f, 216f, 264f, 312f, 360f))
    }

    @Test fun offFloatingOrEmptyHasNoRow() {
        assertEquals(0, row(412, 868, 348, hasButtons = false))
        assertEquals(0, row(412, 868, 348, available = false))
    }
}
